package com.alfian.kasir

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class BackupCryptoException(message: String) : Exception(message)

object BackupCrypto {
    val MAGIC: ByteArray = "KASIRBK1".toByteArray(StandardCharsets.US_ASCII)
    val SQLITE_MAGIC: ByteArray = "SQLite format 3\u0000".toByteArray(StandardCharsets.US_ASCII)

    const val FORMAT_VERSION = 1
    const val KDF_ID_PBKDF2_HMAC_SHA256_UTF8_NFC = 1
    const val CIPHER_ID_AES_256_GCM = 1
    const val ITERATIONS = 600_000
    const val SALT_BYTES = 32
    const val NONCE_PREFIX_BYTES = 8
    const val TAG_BYTES = 16
    const val TAG_BITS = 128
    const val CHUNK_SIZE = 1_048_576
    const val HEADER_BODY_BYTES = 62
    const val HEADER_BYTES = 74
    const val RECORD_HEADER_BYTES = 5
    const val MAX_PLAINTEXT_BYTES = 1_073_741_824L
    const val MAX_CHUNKS = 1_024L
    const val MAX_ENCRYPTED_BYTES = HEADER_BYTES + MAX_PLAINTEXT_BYTES + MAX_CHUNKS * (RECORD_HEADER_BYTES + TAG_BYTES)
    const val MIN_PASSPHRASE_CODE_POINTS = 12
    const val MAX_PASSPHRASE_CODE_POINTS = 512
    const val MAX_PASSPHRASE_UTF8_BYTES = 2_048

    data class Header(
        val storedBytes: ByteArray,
        val salt: ByteArray,
        val noncePrefix: ByteArray,
        val plaintextLength: Long,
        val chunkCount: Long,
        val lastChunkLength: Long,
        val expectedEncryptedLength: Long
    )

    enum class BackupType { ENCRYPTED, LEGACY_SQLITE }

    fun passwordBytesForBackup(passphrase: CharSequence, confirmation: CharSequence): ByteArray {
        val passwordBytes = normalizeAndValidate(passphrase)
        val confirmationBytes = try {
            normalizeAndValidate(confirmation)
        } catch (e: BackupCryptoException) {
            passwordBytes.fill(0)
            throw BackupCryptoException("Konfirmasi password backup tidak valid.")
        }
        try {
            if (!MessageDigest.isEqual(passwordBytes, confirmationBytes)) {
                passwordBytes.fill(0)
                throw BackupCryptoException("Konfirmasi password backup tidak sama.")
            }
            return passwordBytes
        } finally {
            confirmationBytes.fill(0)
        }
    }

    fun passwordBytesForRestore(passphrase: CharSequence): ByteArray = normalizeAndValidate(passphrase)

    fun normalizeAndValidate(passphrase: CharSequence): ByteArray {
        val raw = passphrase.toString()
        if (raw.isEmpty()) throw BackupCryptoException("Password backup tidak boleh kosong.")
        rejectNulAndUnpairedSurrogates(raw)
        val normalized = Normalizer.normalize(raw, Normalizer.Form.NFC)
        rejectNulAndUnpairedSurrogates(normalized)
        val codePoints = Character.codePointCount(normalized, 0, normalized.length)
        if (codePoints < MIN_PASSPHRASE_CODE_POINTS) {
            throw BackupCryptoException("Password backup minimal 12 karakter.")
        }
        if (codePoints > MAX_PASSPHRASE_CODE_POINTS) {
            throw BackupCryptoException("Password backup maksimal 512 karakter.")
        }
        val encoder = StandardCharsets.UTF_8.newEncoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val encoded = try {
            encoder.encode(CharBuffer.wrap(normalized))
        } catch (_: Exception) {
            throw BackupCryptoException("Password backup mengandung karakter tidak valid.")
        }
        val bytes = ByteArray(encoded.remaining())
        encoded.get(bytes)
        if (bytes.size > MAX_PASSPHRASE_UTF8_BYTES) {
            bytes.fill(0)
            throw BackupCryptoException("Password backup terlalu panjang.")
        }
        if (bytes.isEmpty()) throw BackupCryptoException("Password backup tidak boleh kosong.")
        return bytes
    }

    fun deriveKey(passwordBytes: ByteArray, salt: ByteArray, iterations: Int): ByteArray {
        if (passwordBytes.isEmpty()) throw BackupCryptoException("Password backup tidak boleh kosong.")
        if (salt.isEmpty()) throw BackupCryptoException("Salt backup tidak valid.")
        if (iterations <= 0) throw BackupCryptoException("Iteration KDF tidak valid.")

        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(passwordBytes, "HmacSHA256"))
        val hLen = mac.macLength
        val dkLen = 32
        val blockCount = (dkLen + hLen - 1) / hLen
        val derived = ByteArray(dkLen)
        var offset = 0
        val blockIndexBytes = ByteArray(4)
        try {
            for (block in 1..blockCount) {
                putU32(blockIndexBytes, 0, block.toLong())
                mac.reset()
                mac.update(salt)
                mac.update(blockIndexBytes)
                var u = mac.doFinal()
                val t = u.copyOf()
                try {
                    for (round in 2..iterations) {
                        mac.reset()
                        val next = mac.doFinal(u)
                        u.fill(0)
                        u = next
                        for (i in t.indices) {
                            t[i] = (t[i].toInt() xor u[i].toInt()).toByte()
                        }
                    }
                    val copyLength = minOf(hLen, dkLen - offset)
                    System.arraycopy(t, 0, derived, offset, copyLength)
                    offset += copyLength
                } finally {
                    u.fill(0)
                    t.fill(0)
                }
            }
            return derived
        } catch (e: BackupCryptoException) {
            derived.fill(0)
            throw e
        } catch (e: Exception) {
            derived.fill(0)
            throw BackupCryptoException("KDF backup gagal: ${e.javaClass.simpleName}")
        } finally {
            blockIndexBytes.fill(0)
        }
    }

    fun encrypt(
        input: InputStream,
        plaintextLength: Long,
        output: OutputStream,
        passwordBytes: ByteArray,
        random: SecureRandom = SecureRandom()
    ) {
        validatePlaintextLength(plaintextLength)
        val salt = ByteArray(SALT_BYTES)
        val noncePrefix = ByteArray(NONCE_PREFIX_BYTES)
        random.nextBytes(salt)
        random.nextBytes(noncePrefix)
        val headerBytes = buildHeader(salt, noncePrefix, plaintextLength)
        val header = validateHeader(headerBytes, expectedEncryptedLength(plaintextLength))
        val key = deriveKey(passwordBytes, salt, ITERATIONS)
        try {
            output.write(headerBytes)
            val buffer = ByteArray(CHUNK_SIZE)
            var remaining = plaintextLength
            var index = 0L
            while (remaining > 0L) {
                val expectedLength = minOf(CHUNK_SIZE.toLong(), remaining).toInt()
                readExactly(input, buffer, expectedLength, "Snapshot database berakhir lebih awal.")
                val finalChunk = remaining == expectedLength.toLong()
                val cipherText = cryptChunk(
                    Cipher.ENCRYPT_MODE,
                    key,
                    headerBytes,
                    noncePrefix,
                    index,
                    finalChunk,
                    buffer,
                    expectedLength
                )
                val recordHeader = ByteArray(RECORD_HEADER_BYTES)
                putU32(recordHeader, 0, cipherText.size.toLong())
                recordHeader[4] = if (finalChunk) 1 else 0
                output.write(recordHeader)
                output.write(cipherText)
                cipherText.fill(0)
                remaining -= expectedLength.toLong()
                if (!finalChunk) {
                    if (index >= header.chunkCount - 1L) throw BackupCryptoException("Jumlah chunk backup tidak konsisten.")
                    index++
                }
            }
            if (input.read() != -1) throw BackupCryptoException("Snapshot database lebih panjang dari metadata backup.")
            output.flush()
        } finally {
            key.fill(0)
            salt.fill(0)
            noncePrefix.fill(0)
        }
    }

    fun decrypt(
        input: InputStream,
        output: OutputStream,
        passwordBytes: ByteArray,
        fileLength: Long? = null
    ): Header {
        val headerBytes = ByteArray(HEADER_BYTES)
        readExactly(input, headerBytes, HEADER_BYTES, "Header backup terenkripsi tidak lengkap.")
        val header = validateHeader(headerBytes, fileLength)
        val key = deriveKey(passwordBytes, header.salt, ITERATIONS)
        try {
            var accumulated = 0L
            val recordHeader = ByteArray(RECORD_HEADER_BYTES)
            for (index in 0L until header.chunkCount) {
                readExactly(input, recordHeader, RECORD_HEADER_BYTES, "Chunk backup tidak lengkap.")
                val cipherLength = getU32(recordHeader, 0)
                val finalFlag = recordHeader[4].toInt() and 0xff
                val expectedPlainLength = if (index == header.chunkCount - 1L) header.lastChunkLength else CHUNK_SIZE.toLong()
                val expectedCipherLength = expectedPlainLength + TAG_BYTES
                val expectedFinal = if (index == header.chunkCount - 1L) 1 else 0
                if (cipherLength != expectedCipherLength) throw BackupCryptoException("Panjang chunk backup tidak valid.")
                if (finalFlag != expectedFinal) throw BackupCryptoException("Penanda akhir chunk backup tidak valid.")
                if (index > 0xFFFF_FFFFL) throw BackupCryptoException("Counter chunk backup overflow.")
                if (index == 0xFFFF_FFFFL && expectedFinal == 0) throw BackupCryptoException("Counter chunk backup overflow.")
                val cipherText = ByteArray(cipherLength.toInt())
                try {
                    readExactly(input, cipherText, cipherText.size, "Data chunk backup tidak lengkap.")
                    val plainText = try {
                        cryptChunk(
                            Cipher.DECRYPT_MODE,
                            key,
                            headerBytes,
                            header.noncePrefix,
                            index,
                            expectedFinal == 1,
                            cipherText,
                            cipherText.size
                        )
                    } catch (_: AEADBadTagException) {
                        throw BackupCryptoException("Password backup salah atau file backup rusak.")
                    }
                    try {
                        if (plainText.size.toLong() != expectedPlainLength) {
                            throw BackupCryptoException("Panjang plaintext chunk tidak valid.")
                        }
                        output.write(plainText)
                        accumulated += plainText.size.toLong()
                        if (accumulated > header.plaintextLength) {
                            throw BackupCryptoException("Plaintext backup melebihi metadata.")
                        }
                    } finally {
                        plainText.fill(0)
                    }
                } finally {
                    cipherText.fill(0)
                }
            }
            if (accumulated != header.plaintextLength) throw BackupCryptoException("Panjang plaintext backup tidak cocok.")
            if (input.read() != -1) throw BackupCryptoException("Ada data tambahan setelah chunk terakhir.")
            output.flush()
            return header
        } finally {
            key.fill(0)
        }
    }

    fun readAndValidateHeader(input: InputStream, fileLength: Long?): Header {
        val headerBytes = ByteArray(HEADER_BYTES)
        readExactly(input, headerBytes, HEADER_BYTES, "Header backup terenkripsi tidak lengkap.")
        return validateHeader(headerBytes, fileLength)
    }

    fun detectType(prefix: ByteArray): BackupType {
        if (prefix.size >= MAGIC.size && prefix.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
            return BackupType.ENCRYPTED
        }
        if (prefix.size >= SQLITE_MAGIC.size && prefix.copyOfRange(0, SQLITE_MAGIC.size).contentEquals(SQLITE_MAGIC)) {
            return BackupType.LEGACY_SQLITE
        }
        throw BackupCryptoException("Format file backup tidak dikenali.")
    }

    fun validateHeader(headerBytes: ByteArray, fileLength: Long?): Header {
        if (headerBytes.size != HEADER_BYTES) throw BackupCryptoException("Panjang header backup tidak valid.")
        if (!headerBytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
            throw BackupCryptoException("Magic backup terenkripsi tidak valid.")
        }
        val headerLength = getU32(headerBytes, 8)
        if (headerLength != HEADER_BODY_BYTES.toLong()) throw BackupCryptoException("Panjang body header backup tidak valid.")
        val version = getU16(headerBytes, 12)
        if (version != FORMAT_VERSION) throw BackupCryptoException("Versi format backup tidak didukung.")
        val kdfId = headerBytes[14].toInt() and 0xff
        if (kdfId != KDF_ID_PBKDF2_HMAC_SHA256_UTF8_NFC) throw BackupCryptoException("KDF backup tidak didukung.")
        val iterations = getU32(headerBytes, 15)
        if (iterations != ITERATIONS.toLong()) throw BackupCryptoException("Iteration KDF backup tidak diizinkan.")
        val saltLength = headerBytes[19].toInt() and 0xff
        if (saltLength != SALT_BYTES) throw BackupCryptoException("Panjang salt backup tidak valid.")
        val cipherId = headerBytes[52].toInt() and 0xff
        if (cipherId != CIPHER_ID_AES_256_GCM) throw BackupCryptoException("Cipher backup tidak didukung.")
        val tagLength = headerBytes[53].toInt() and 0xff
        if (tagLength != TAG_BYTES) throw BackupCryptoException("Panjang tag backup tidak valid.")
        val chunkSize = getU32(headerBytes, 54)
        if (chunkSize != CHUNK_SIZE.toLong()) throw BackupCryptoException("Ukuran chunk backup tidak valid.")
        val plaintextLength = getU64(headerBytes, 66)
        validatePlaintextLength(plaintextLength)
        val chunkCount = chunkCount(plaintextLength)
        val lastChunkLength = plaintextLength - CHUNK_SIZE.toLong() * (chunkCount - 1L)
        if (lastChunkLength < 1L || lastChunkLength > CHUNK_SIZE.toLong()) {
            throw BackupCryptoException("Panjang chunk terakhir tidak valid.")
        }
        val expectedLength = expectedEncryptedLength(plaintextLength)
        if (fileLength != null) {
            if (fileLength < HEADER_BYTES + RECORD_HEADER_BYTES + TAG_BYTES + 1L) {
                throw BackupCryptoException("File backup terenkripsi terlalu pendek.")
            }
            if (fileLength != expectedLength) throw BackupCryptoException("Panjang file backup terenkripsi tidak konsisten.")
        }
        return Header(
            storedBytes = headerBytes.copyOf(),
            salt = headerBytes.copyOfRange(20, 52),
            noncePrefix = headerBytes.copyOfRange(58, 66),
            plaintextLength = plaintextLength,
            chunkCount = chunkCount,
            lastChunkLength = lastChunkLength,
            expectedEncryptedLength = expectedLength
        )
    }

    fun expectedEncryptedLength(plaintextLength: Long): Long {
        validatePlaintextLength(plaintextLength)
        val chunks = chunkCount(plaintextLength)
        return HEADER_BYTES + plaintextLength + chunks * (RECORD_HEADER_BYTES + TAG_BYTES)
    }

    private fun buildHeader(salt: ByteArray, noncePrefix: ByteArray, plaintextLength: Long): ByteArray {
        val header = ByteArray(HEADER_BYTES)
        System.arraycopy(MAGIC, 0, header, 0, MAGIC.size)
        putU32(header, 8, HEADER_BODY_BYTES.toLong())
        putU16(header, 12, FORMAT_VERSION)
        header[14] = KDF_ID_PBKDF2_HMAC_SHA256_UTF8_NFC.toByte()
        putU32(header, 15, ITERATIONS.toLong())
        header[19] = SALT_BYTES.toByte()
        System.arraycopy(salt, 0, header, 20, SALT_BYTES)
        header[52] = CIPHER_ID_AES_256_GCM.toByte()
        header[53] = TAG_BYTES.toByte()
        putU32(header, 54, CHUNK_SIZE.toLong())
        System.arraycopy(noncePrefix, 0, header, 58, NONCE_PREFIX_BYTES)
        putU64(header, 66, plaintextLength)
        return header
    }

    private fun cryptChunk(
        mode: Int,
        key: ByteArray,
        headerBytes: ByteArray,
        noncePrefix: ByteArray,
        index: Long,
        finalChunk: Boolean,
        data: ByteArray,
        length: Int
    ): ByteArray {
        if (index < 0L || index > 0xFFFF_FFFFL) throw BackupCryptoException("Counter chunk backup overflow.")
        val nonce = ByteArray(12)
        System.arraycopy(noncePrefix, 0, nonce, 0, NONCE_PREFIX_BYTES)
        putU32(nonce, 8, index)
        val cipherLengthForAad = if (mode == Cipher.ENCRYPT_MODE) length.toLong() + TAG_BYTES else length.toLong()
        val aad = ByteArrayOutputStream(headerBytes.size + 9).apply {
            write(headerBytes)
            val indexBytes = ByteArray(4)
            putU32(indexBytes, 0, index)
            write(indexBytes)
            write(if (finalChunk) 1 else 0)
            val lengthBytes = ByteArray(4)
            putU32(lengthBytes, 0, cipherLengthForAad)
            write(lengthBytes)
        }.toByteArray()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad)
        return cipher.doFinal(data, 0, length)
    }

    private fun validatePlaintextLength(plaintextLength: Long) {
        if (plaintextLength <= 0L) throw BackupCryptoException("Panjang database backup tidak valid.")
        if (plaintextLength > MAX_PLAINTEXT_BYTES) throw BackupCryptoException("Backup database melebihi batas 1 GiB.")
        val chunks = chunkCount(plaintextLength)
        if (chunks < 1L || chunks > MAX_CHUNKS) throw BackupCryptoException("Jumlah chunk backup tidak valid.")
    }

    private fun chunkCount(plaintextLength: Long): Long {
        if (plaintextLength <= 0L) return 0L
        return ((plaintextLength - 1L) / CHUNK_SIZE.toLong()) + 1L
    }

    private fun readExactly(input: InputStream, target: ByteArray, length: Int, message: String) {
        var offset = 0
        while (offset < length) {
            val read = try {
                input.read(target, offset, length - offset)
            } catch (e: IOException) {
                throw BackupCryptoException(message)
            }
            if (read < 0) throw BackupCryptoException(message)
            if (read == 0) continue
            offset += read
        }
    }

    private fun rejectNulAndUnpairedSurrogates(value: String) {
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '\u0000') throw BackupCryptoException("Password backup mengandung karakter tidak valid.")
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 >= value.length || !Character.isLowSurrogate(value[i + 1])) {
                    throw BackupCryptoException("Password backup mengandung karakter tidak valid.")
                }
                i += 2
            } else if (Character.isLowSurrogate(ch)) {
                throw BackupCryptoException("Password backup mengandung karakter tidak valid.")
            } else {
                i++
            }
        }
    }

    private fun putU16(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value ushr 8).toByte()
        target[offset + 1] = value.toByte()
    }

    private fun putU32(target: ByteArray, offset: Int, value: Long) {
        target[offset] = (value ushr 24).toByte()
        target[offset + 1] = (value ushr 16).toByte()
        target[offset + 2] = (value ushr 8).toByte()
        target[offset + 3] = value.toByte()
    }

    private fun putU64(target: ByteArray, offset: Int, value: Long) {
        for (i in 0 until 8) {
            target[offset + i] = (value ushr (56 - i * 8)).toByte()
        }
    }

    private fun getU16(source: ByteArray, offset: Int): Int {
        return ((source[offset].toInt() and 0xff) shl 8) or (source[offset + 1].toInt() and 0xff)
    }

    private fun getU32(source: ByteArray, offset: Int): Long {
        return ((source[offset].toLong() and 0xffL) shl 24) or
            ((source[offset + 1].toLong() and 0xffL) shl 16) or
            ((source[offset + 2].toLong() and 0xffL) shl 8) or
            (source[offset + 3].toLong() and 0xffL)
    }

    private fun getU64(source: ByteArray, offset: Int): Long {
        var value = 0L
        for (i in 0 until 8) {
            value = (value shl 8) or (source[offset + i].toLong() and 0xffL)
        }
        if (value < 0L) throw BackupCryptoException("Panjang database backup tidak valid.")
        return value
    }
}
