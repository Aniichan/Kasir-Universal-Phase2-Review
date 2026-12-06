package com.alfian.kasir

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupCryptoTest {
    private val salt = ByteArray(32) { it.toByte() }

    @Test
    fun pbkdf2AsciiVectorsMatchPython() {
        val password = BackupCrypto.normalizeAndValidate("kasir universal 2026")
        try {
            assertEquals("b629e5286fb506d650e9c3fe302e8a563b73b7c4ac18e4e2ef7984305d1033be", hex(BackupCrypto.deriveKey(password, salt, 1)))
            assertEquals("5557a7c2ed8963c0610c2d78f35889ec6b1a8cc12f33665cf3c3b1295fa62126", hex(BackupCrypto.deriveKey(password, salt, 2)))
            assertEquals("99fc8b38f8cbdfefe54ad7806b1aef5abb9e3916ef80fe91608e14688ea1c2eb", hex(BackupCrypto.deriveKey(password, salt, 4096)))
            assertEquals("2f2696d93e80893741ce5caed6c5fcdbc20255357761a41e8ef9fe881b501816", hex(BackupCrypto.deriveKey(password, salt, 600000)))
        } finally {
            password.fill(0)
        }
    }

    @Test
    fun pbkdf2UnicodeVectorsMatchPython() {
        assertVector("toko berkah jaya", "37b72157fb490f4a7bb6d9de8279c900c2c8325250c0d007ee6780a8e73e166c", "ed11bbc109458f3f880ae988dee940c6f9ec3b25f181d5cd2fffd3bb7d2b0741")
        assertVector("toko café berkah", "d589b8e2353fa4de09a10537e1cd922f8566d5e121f5d34ef6756b02b2f07428", "0bd2500a4bd2ed4d84e0e79acb52e437eda96c8be6e91a4c09d82051b8dc8c03")
        assertVector("toko cafe\u0301 berkah", "d589b8e2353fa4de09a10537e1cd922f8566d5e121f5d34ef6756b02b2f07428", "0bd2500a4bd2ed4d84e0e79acb52e437eda96c8be6e91a4c09d82051b8dc8c03")
        assertVector("kasir 🔐 toko", "9954a75a4592e6a13b8aa83aefca7de7f33f68e9510b371f2a2c98f842269a35", "f11dca5148f850d3a926439ca08e975048ac3300d5cc611111f49f650307b424")
        assertVector("kasir 𐍈 toko", "a14c57de79dd6270ff984b4b62cb6c46e7c78e2f761579ab370d2ccfa2ce6142", "9e564b186352a45eff407915a035c0c81a76ec83df97dcd2e54b1b8f14bdda1a")
        assertVector("  kasir universal  ", "1a691f4631c76e67ffde2033c3174c016443fa5dcc38c6b83ad7b56d597cfc1b", "16a55c23a9a4378db2d3b56add76393e2f67f71efdbe7d703e82002a1e63607a")
    }

    @Test
    fun pbkdf2LongPassphraseVectorMatchesPython() {
        val passphrase = "kasir universal ".repeat(13).substring(0, 200)
        assertVector(passphrase, "372b006c91bb312d3222d4eefe67bf7b7184d392c5f2b1d23a4236057b1f7482", "1ed290902e6fa235574bcd65c2c6d8513a8519beb4e0a4c72ca1b4a2d5820639")
    }

    @Test
    fun passphrasePolicyRejectsInvalidInput() {
        assertCryptoFails { BackupCrypto.normalizeAndValidate("") }
        assertCryptoFails { BackupCrypto.normalizeAndValidate("pendek") }
        assertCryptoFails { BackupCrypto.normalizeAndValidate("a".repeat(513)) }
        assertCryptoFails { BackupCrypto.normalizeAndValidate("kasir\u0000universal") }
        assertCryptoFails { BackupCrypto.normalizeAndValidate("kasir \uD800 universal") }
        assertCryptoFails { BackupCrypto.passwordBytesForBackup("kasir universal 2026", "kasir universal 2027") }
    }

    @Test
    fun encryptDecryptRoundTripMultiChunk() {
        val plain = ByteArray(BackupCrypto.CHUNK_SIZE + 123) { (it % 251).toByte() }
        val encrypted = encrypt(plain)
        assertTrue(encrypted.copyOfRange(0, 8).contentEquals(BackupCrypto.MAGIC))
        assertFalse(encrypted.copyOfRange(0, 16).contentEquals(BackupCrypto.SQLITE_MAGIC))
        val restored = decrypt(encrypted)
        assertArrayEquals(plain, restored)
    }

    @Test
    fun wrongPasswordFails() {
        val encrypted = encrypt("database".toByteArray())
        val wrong = BackupCrypto.normalizeAndValidate("password salah 2026")
        try {
            assertCryptoFails {
                BackupCrypto.decrypt(ByteArrayInputStream(encrypted), ByteArrayOutputStream(), wrong, encrypted.size.toLong())
            }
        } finally {
            wrong.fill(0)
        }
    }

    @Test
    fun tamperingFails() {
        val plain = ByteArray(BackupCrypto.CHUNK_SIZE + 10) { (it % 97).toByte() }
        val encrypted = encrypt(plain)
        assertCryptoFails { decrypt(encrypted.copyOf().also { it[20] = (it[20].toInt() xor 1).toByte() }) }
        assertCryptoFails { decrypt(encrypted.copyOf().also { it[90] = (it[90].toInt() xor 1).toByte() }) }
        assertCryptoFails { decrypt(encrypted.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 1).toByte() }) }
        assertCryptoFails { decrypt(encrypted.copyOf(encrypted.size - 1)) }
        assertCryptoFails { decrypt(encrypted + byteArrayOf(0)) }
        assertCryptoFails { decrypt(encrypted.copyOf().also { it[18] = (it[18].toInt() xor 1).toByte() }) }
    }

    @Test
    fun chunkReorderAndDuplicateFail() {
        val plain = ByteArray(BackupCrypto.CHUNK_SIZE + 10) { (it % 89).toByte() }
        val encrypted = encrypt(plain)
        val firstRecordStart = BackupCrypto.HEADER_BYTES
        val firstRecordLength = BackupCrypto.RECORD_HEADER_BYTES + BackupCrypto.CHUNK_SIZE + BackupCrypto.TAG_BYTES
        val secondRecordStart = firstRecordStart + firstRecordLength
        val reordered = encrypted.copyOfRange(0, firstRecordStart) +
            encrypted.copyOfRange(secondRecordStart, encrypted.size) +
            encrypted.copyOfRange(firstRecordStart, secondRecordStart)
        assertCryptoFails { decrypt(reordered) }
        val duplicated = encrypted.copyOfRange(0, secondRecordStart) +
            encrypted.copyOfRange(firstRecordStart, secondRecordStart) +
            encrypted.copyOfRange(secondRecordStart, encrypted.size)
        assertCryptoFails { decrypt(duplicated) }
    }

    @Test
    fun headerValidationRejectsFutureAndOversized() {
        val encrypted = encrypt("database".toByteArray())
        val future = encrypted.copyOf()
        future[13] = 2
        assertCryptoFails { decrypt(future) }
        val oversized = encrypted.copyOf()
        oversized[66] = 0x7f
        assertCryptoFails { decrypt(oversized) }
    }

    @Test
    fun detectLegacyAndEncryptedMagic() {
        assertEquals(BackupCrypto.BackupType.ENCRYPTED, BackupCrypto.detectType(BackupCrypto.MAGIC + byteArrayOf(0)))
        assertEquals(BackupCrypto.BackupType.LEGACY_SQLITE, BackupCrypto.detectType(BackupCrypto.SQLITE_MAGIC))
        assertCryptoFails { BackupCrypto.detectType("bukan backup".toByteArray()) }
    }

    private fun assertVector(passphrase: String, expected4096: String, expected600000: String) {
        val password = BackupCrypto.normalizeAndValidate(passphrase)
        try {
            assertEquals(expected4096, hex(BackupCrypto.deriveKey(password, salt, 4096)))
            assertEquals(expected600000, hex(BackupCrypto.deriveKey(password, salt, 600000)))
        } finally {
            password.fill(0)
        }
    }

    private fun encrypt(plain: ByteArray): ByteArray {
        val password = BackupCrypto.normalizeAndValidate("kasir universal 2026")
        try {
            val output = ByteArrayOutputStream()
            BackupCrypto.encrypt(ByteArrayInputStream(plain), plain.size.toLong(), output, password, DeterministicRandom())
            return output.toByteArray()
        } finally {
            password.fill(0)
        }
    }

    private fun decrypt(encrypted: ByteArray): ByteArray {
        val password = BackupCrypto.normalizeAndValidate("kasir universal 2026")
        try {
            val output = ByteArrayOutputStream()
            BackupCrypto.decrypt(ByteArrayInputStream(encrypted), output, password, encrypted.size.toLong())
            return output.toByteArray()
        } finally {
            password.fill(0)
        }
    }

    private fun assertCryptoFails(block: () -> Unit) {
        try {
            block()
            fail("Expected BackupCryptoException")
        } catch (e: BackupCryptoException) {
            assertTrue(e.message?.isNotBlank() == true)
        }
    }

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    private class DeterministicRandom : SecureRandom() {
        private var value = 0
        override fun nextBytes(bytes: ByteArray) {
            for (i in bytes.indices) {
                bytes[i] = value.toByte()
                value = (value + 1) % 251
            }
        }
    }
}
