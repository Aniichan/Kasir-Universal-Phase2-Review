# KASIR UNIVERSAL — PHASE 2 FINAL REPORT

Date: 2026-12-06
Phase: 2 — Encrypted Backup Implementation
Repository scope: Muse working copy `~/workspace/projects/Kasir-Universal-review`, branch `audit/kasir-universal-20261206`
GitHub main modified by assistant: **No**

## Status summary

| Area | Status |
|---|---|
| IMPLEMENTATION | DONE |
| BUILD | PASS |
| UNIT TEST | PASS — 24 tests |
| REGRESSION TEST | PASS — R01–R18 |
| API COMPATIBILITY | NOT TESTED on API 23/25/26+ devices |
| PERFORMANCE | JVM synthetic measured; Android device performance NOT MEASURED |
| PHYSICAL DEVICE | NOT TESTED |
| SECURITY REVIEW | PARTIAL — unit/grep review pass; provider/device proof pending |
| RELEASE READINESS | NOT READY |

Phase 2 approval authorized implementation only. This report does not claim commercial readiness and does not publish a release APK.

## Files changed in Phase 2

Phase 2 source backup was created before implementation at `audit/backup-pre-phase2-20261206/` in the working copy.

| File | Change | Reason |
|---|---|---|
| `app/src/main/java/com/alfian/kasir/BackupCrypto.kt` | New | PBKDF2-HMAC-SHA256 byte-based KDF, passphrase policy, KASIRBK1 format, AES-256-GCM chunk encrypt/decrypt, strict header/chunk validation |
| `app/src/main/java/com/alfian/kasir/MainActivity.kt` | Modified | Backup passphrase dialog, encrypted backup workflow, SAF encrypted output verification, restore type detection, encrypted restore passphrase dialog, legacy warning, progress dialogs, restore replacement integration |
| `app/src/test/java/com/alfian/kasir/BackupCryptoTest.kt` | New | PBKDF2 vectors vs Python, passphrase policy, round-trip, tamper, reorder/duplicate, future/oversized header, magic detection |

No Phase 2 change was made to database schema, Gradle dependencies, AndroidManifest, licensing, GitHub main, or existing owner backup files.

## Encryption format implementation

- Magic: `KASIRBK1`
- Extension: `.kasirbak`
- Header: fixed 74 bytes total; 62-byte v1 body
- Integers: unsigned big-endian
- KDF ID: `1` only — byte-based PBKDF2-HMAC-SHA256 with UTF-8 NFC password bytes
- Iterations: exactly 600,000; all other values rejected before KDF
- Salt: 32 bytes from `SecureRandom`
- Cipher: AES-256-GCM, 128-bit tag
- Chunk size: 1,048,576 plaintext bytes
- Nonce: 8-byte random prefix || uint32_be(chunk_index)
- AAD: stored header bytes || uint32_be(chunk_index) || final_flag || uint32_be(ciphertext_length)
- Maximum plaintext backup size: 1 GiB
- Maximum chunks: 1,024
- Restore detects encrypted vs legacy by magic bytes, not extension
- Legacy SQLite `.db` restore remains supported after explicit unencrypted warning

Validation implemented before KDF: magic, exact v1 header length, format version allowlist, KDF ID allowlist, exact iterations, salt/cipher/tag/chunk parameters, nonzero plaintext length, 1 GiB cap, chunk-count and last-chunk consistency, expected encrypted length, impossible file length rejection.

Validation during restore: expected chunk count, expected plaintext/ciphertext lengths, final flag, missing/reordered/duplicated/extra chunk rejection through sequential index/AAD/length checks, counter overflow guard, trailing-byte rejection, truncation rejection, every GCM tag verified, bounded 1 MiB streaming buffers.

## PBKDF2 implementation and vector results

Implementation uses explicit password bytes and platform JCA `Mac` `HmacSHA256`. It does not depend on `PBEKeySpec` Unicode conversion.

Password bytes are UTF-8 encoding of NFC-normalized passphrase. Policy: minimum 12 Unicode code points, maximum 512 code points, maximum 2048 UTF-8 bytes, reject empty/NUL/unpaired surrogates, preserve spaces, never trim/truncate, confirmation must match after NFC.

JVM unit vectors matched Python `hashlib.pbkdf2_hmac('sha256', password_bytes, salt, iterations, 32)` for:

- Iterations 1, 2, 4096, 600000
- ASCII
- Indonesian text
- Accented composed and decomposed Unicode
- Emoji and astral characters
- 200-code-point passphrase
- Passphrases exceeding 64 UTF-8 bytes
- Leading/trailing spaces

API 23, API 25, and API 26+ device/emulator vector verification: **NOT TESTED**. No emulator/device was available in this environment during Phase 2 execution. JVM vector pass must not be treated as Android provider proof.

## Backup workflow implemented

1. User enters separate backup passphrase and confirmation.
2. App creates SQLite snapshot with existing `VACUUM INTO` approach.
3. Snapshot is validated for integrity/schema/version.
4. Snapshot is encrypted to temporary `.kasirbak`.
5. Encrypted temp file is decrypted to temporary verification DB.
6. Verification DB is validated and SHA-256 compared with snapshot.
7. Encrypted file is written through SAF.
8. SAF output is read back and SHA-256 compared with encrypted temp hash.
9. Success is reported only after read-back verification.

Cancelled picker, partial write, encryption failure, verification failure, or read-back failure is not reported as success.

## Restore workflow implemented

1. Selected file is copied to app-private temp storage with size cap.
2. Backup type is detected by magic bytes.
3. Encrypted backup header is validated before passphrase KDF work.
4. User enters backup passphrase.
5. Backup is decrypted to app-private candidate DB file.
6. All tags, lengths, final chunk, and EOF are verified.
7. Candidate DB is validated for integrity/version/tables/columns/indexes.
8. Existing safety snapshot is created.
9. Existing recovery journal and rollback replacement flow is used.
10. Replaced DB is validated.
11. Recovery journal is cleared only after confirmed success.

Legacy `.db` restore shows an explicit unencrypted-backup warning before continuing.

## C01–C40 results

| ID | Result | Evidence / limitation |
|---|---|---|
| C01 | NOT TESTED | JVM PBKDF2 vectors pass; API 26+ device vector not run |
| C02 | NOT TESTED | Phase 1 SHA1 fallback superseded by Phase 1.1; API 23 device vector not run |
| C03 | NOT TESTED | JVM ASCII vector passes; cross-device proof not run |
| C04 | NOT TESTED | JVM Indonesian/Unicode vectors pass; cross-device proof not run |
| C05 | NOT TESTED | JVM emoji/astral vectors pass; device proof not run |
| C06 | NOT TESTED | JVM long-passphrase vector passes; device proof not run |
| C07 | NOT TESTED | Unit encrypt proves magic and round-trip; Android DB/SAF backup not run |
| C08 | PASS | Unit test rejects empty passphrase |
| C09 | PASS | Unit test rejects short passphrase |
| C10 | PASS | Unit test rejects confirmation mismatch |
| C11 | NOT TESTED | Production uses SecureRandom; two-backup randomness test not run |
| C12 | NOT TESTED | Unit decrypt round-trip passes; Android DB restore not run |
| C13 | NOT TESTED | Unit wrong-password decrypt fails; active-DB-unchanged device proof not run |
| C14 | PASS | Unit header tamper fails |
| C15 | PASS | Unit ciphertext tamper fails |
| C16 | PASS | Unit tag tamper fails |
| C17 | PASS | Unit truncation fails |
| C18 | PASS | Unit trailing garbage fails |
| C19 | PASS | Unit chunk reorder fails |
| C20 | PASS | Unit chunk duplication fails |
| C21 | PASS | Unit iteration/header tamper fails |
| C22 | NOT TESTED | Legacy magic detection unit passes; Android legacy restore/warning not run |
| C23 | PASS | Unit future format version rejected |
| C24 | NOT TESTED | Corrupt DB after decrypt Android validation not run |
| C25 | NOT TESTED | DB version 6 restore not run |
| C26 | NOT TESTED | DB version 10 restore not run |
| C27 | NOT TESTED | Future DB version rejection not run on Android |
| C28 | NOT TESTED | SAF backup cancellation not run |
| C29 | NOT TESTED | SAF restore cancellation not run |
| C30 | NOT TESTED | Kill during decrypt not run |
| C31 | NOT TESTED | Kill during DB replacement not run |
| C32 | NOT TESTED | JVM small benchmark measured; device small backup/restore not run |
| C33 | NOT TESTED | JVM large benchmark measured; device large backup/restore not run |
| C34 | NOT TESTED | API 23 device/emulator not available |
| C35 | PASS | Existing unit tests pass: calculations and password hash |
| C36 | PASS | R01–R18 regression script passes; crypto unit tests pass |
| C37 | PASS | Grep review found no stored backup passphrase/derived key in app code; test passphrases exist only in unit tests |
| C38 | PASS | Grep review found no backup passphrase/key logging in backup path |
| C39 | NOT TESTED | Forgotten-password warning implemented; device UX not run |
| C40 | NOT TESTED | Legacy warning implemented; device UX not run |

## Existing regression results

- Unit tests: **PASS**, 24 tests total
  - `BackupCryptoTest`: 10 PASS
  - `KasirCalculationsTest`: 12 PASS
  - `PasswordHashTest`: 2 PASS
- Regression script: **PASS R01–R18**
- Lint: **PASS** (`lintDebug` BUILD SUCCESSFUL)

## Performance benchmark

Android API 23, API 25, low-end physical, midrange physical, and owner-device benchmarks: **NOT MEASURED**. No Android device/emulator was available.

JVM synthetic benchmark only, 10 measured cycles after 1 warm-up. Synthetic SQLite files used simplified schema with requested product/transaction counts; these are not Android backup/restore timings and exclude snapshot, SQLite validation, SAF, and UI.

| Case | Size bytes | Median | p95 |
|---|---:|---:|---:|
| KDF 600,000 | n/a | 249 ms | 373 ms |
| Small encrypt | 57,344 | 252 ms | 292 ms |
| Small decrypt | 57,344 | 251 ms | 263 ms |
| Medium encrypt | 2,404,352 | 304 ms | 319 ms |
| Medium decrypt | 2,404,352 | 300 ms | 303 ms |
| Large encrypt | 9,617,408 | 462 ms | 472 ms |
| Large decrypt | 9,617,408 | 461 ms | 522 ms |

Peak memory increase: **NOT MEASURED**. Implementation streams in bounded 1 MiB chunk buffers and does not allocate whole-database memory from header values.

Acceptance targets for low-end physical hardware remain unverified.

## APK size delta

Previous debug APK: 5,171,900 bytes
Phase 2 debug APK: 5,190,054 bytes
Delta: **+18,154 bytes**

Phase 2 debug APK SHA-256: `11701e428ee8348d02c23de0afa4bce9760cb8011fa3a293668b4cfa7caf991b`

## Build instructions and result

Build command used:

```bash
export JAVA_HOME=~/workspace/tools/jdk-17
export ANDROID_HOME=~/workspace/tools/android-sdk
export JAVA_TOOL_OPTIONS=-Djava.net.preferIPv4Stack=true
./gradlew --no-daemon testDebugUnitTest assembleDebug
./gradlew --no-daemon lintDebug
bash audit/regression-checks.sh
```

Results:

- `testDebugUnitTest assembleDebug`: BUILD SUCCESSFUL
- `lintDebug`: BUILD SUCCESSFUL
- `audit/regression-checks.sh`: PASS R01–R18

## Security review and remaining risks

Implemented controls:

- AES-256-GCM AEAD for every chunk
- 128-bit GCM tag
- Unique salt and nonce prefix per backup
- Unique chunk nonce counter
- Header authenticated as AAD
- Exact KDF iteration allowlist before KDF
- 1 GiB maximum plaintext backup size
- No SHA-1 fallback
- No `PBEKeySpec` dependency for backup KDF
- Separate backup passphrase
- Temp plaintext verification file deleted after backup verification/failure paths
- Restore candidate temp deleted on failure paths
- No backup passphrase or derived key storage found in code review
- No backup passphrase/key logging found in code review

Remaining risks:

- Android provider compatibility is not yet proven on API 23/25/26+ devices.
- Low-end Android KDF performance is not yet measured.
- SAF cancellation, interruption, kill-during-restore, and recovery-journal behavior are not yet device-tested.
- Weak backup passphrases remain offline-brute-forceable.
- Forgotten backup passphrase is unrecoverable by design.
- Legacy plaintext backups remain readable if copied.
- Header reveals approximate database size and KDF parameters.
- Encryption does not prevent rollback to an older valid backup chosen by the user.
- Physical scanner/printer/SAF behavior remains outside crypto proof and still needs device testing.

## Known limitations and outstanding work

1. Run PBKDF2 vectors on API 23, API 25 if available, and API 26+ Android device/emulator.
2. Benchmark KDF, full backup, and full restore on low-end and midrange physical Android devices.
3. Test SAF backup success/cancel/partial-write behavior on device.
4. Test encrypted restore success, wrong password, legacy restore warning, DB version 6/10/future rejection on device.
5. Test interruption during decrypt and DB replacement.
6. Test install/runtime of Phase 2 debug APK on owner device.
7. Decide release packaging separately; Phase 2 does not authorize commercial release.

## GitHub confirmation

GitHub main was not modified or pushed by the assistant. Work remained in the Muse working copy and branch.
