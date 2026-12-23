# Data Security

What is encrypted today and with which key.

| Threat                                     | Protection                                                     |
|--------------------------------------------|----------------------------------------------------------------|
| Reading the books out of the APK           | preinstalled bundles are encrypted (`BundleCrypto`)            |
| Copying the database file from the device  | `pws.db` is encrypted with SQLCipher                           |

The two keys are independent.

---

## Book bundles

A book arrives as `{bookId}-{variant}-{version}.book.yaml.gz.enc`: downloaded from the `pws-catalog` mirrors, imported from a
file, or preinstalled in `assets/seed-books/` (flavors in `seedBooksByFlavor`, `app-compose/build.gradle.kts`).

- Format and algorithm — `BundleCrypto` (pws-core `:portable-data`): AES-256-CBC + HMAC-SHA256 (encrypt-then-MAC), header `PWSB`.
- A catalog download is checked against the SHA-256 of the catalog before it is decrypted.
- Import from a file and seeding also accept a plain gzip bundle (`decodeBookAuto`).

**Content key.** `data/db-android/build.gradle.kts` bakes it into `BuildConfig` as two XOR'd byte arrays with a new random mask
on every build; `DbKeyConfig.keyHex()` puts them together at run time, `pwsContentKeyHex()` hands it to `:data:content-delivery`.
This hides the key from `strings`, not from someone who reads the code.

- `debug`, `localSeed`: a public key in the build script, so anyone can build and run the app.
- `release`: `db.decrypt.key.prod` from `local.properties`, else the `DB_DECRYPT_KEY_PROD` environment variable (a GitHub Actions
  secret in `release-build.yml`). Never committed.

---

## Database

The file is `pws.db`, opened by `PwsDatabaseProvider` through SQLCipher's `SupportOpenHelperFactory`. In the `localSeed` build
type it is plain SQLite.

**Passphrase** (`data/db-android/…/security/KeyManager.kt`):

- 32 random bytes as 64 hex characters, made at the first launch;
- encrypted with the AES-256-GCM key `pws_db_master_key` of Android Keystore; IV + ciphertext are kept in the
  `SharedPreferences` file `pws_db_security_v2` (written with `apply()`);
- if that file has no passphrase, the one of older versions is read from the `EncryptedSharedPreferences` file
  `pws_db_security`. **Any** error of this read means a new passphrase;
- an error of decrypting the stored passphrase is not handled: the database does not open and the app does not start.

A database file that does not open is deleted only if its schema was never finished (`user_version = 0` with schema objects,
`discardHalfCreatedDatabase`); any other file stays.

The database and both passphrase files are excluded from Android backup and device transfer (`backup_rules.xml`,
`data_extraction_rules.xml`): the Keystore key does not leave the device. User data travels as a YAML copy made by
`PwsBackupAgent`, not encrypted by the app.

---

## Legacy database files

Older versions and the RuStore fork used other file names (`DATABASE_PREV_NAMES` in `migrateDataFromPrevDatabase.kt`): plain
SQLite, and `pws.3.2.3.db` encrypted with the device passphrase. At startup, before anything installs books, their user data is
copied into `pws.db`. A source file is not deleted: it is moved to `databases/legacy-migrated/` once everything has matched,
or after 5 attempts.

---

Last reviewed: 2026-12-23 (user data safety, stage 18.3)
