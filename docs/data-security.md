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
- encrypted with an AES-256-GCM key of Android Keystore; IV + ciphertext are kept in the `SharedPreferences` file
  `pws_db_security_v2`: entry `db_passphrase`, the alias of its key in `db_passphrase_alias` (no such entry —
  `pws_db_master_key`). Written with `commit()`; a passphrase that did not get to the disk is not used for a new database;
- versions up to 3.2.x kept it in the `EncryptedSharedPreferences` file `pws_db_security` (v1). It is only read, never
  written, and its Keystore master key is never made anew.

**Which passphrase is used** (`DatabaseKeys.kt`, locked by `DatabaseKeysTest`). The rule: **a new passphrase is made only when
there is no `pws.db`** (an empty file is no database).

| Stored passphrase               | With a database                                                             | Without one                      |
|---------------------------------|-----------------------------------------------------------------------------|----------------------------------|
| decrypted                       | it                                                                          | it                               |
| refused for good, or damaged    | v1 if it is readable, nothing is written; else **lost**                     | v1 if it is readable, else a new one |
| any other error, 3 attempts     | **unavailable**                                                             | the same                         |
| none                            | v1 if it is readable, saved if possible; v1 not readable — **unavailable**; no v1 — **lost** | the same    |
| the file was not read           | **unavailable**                                                             | the same                         |

"Refused for good" is `AEADBadTagException` and `KeyPermanentlyInvalidatedException`; "no such key" is not, Android says so
after any error of Keystore. *Lost* and *unavailable* change nothing on the phone; the app shows "Your data could not be opened" with
"Try again" instead of its screens, and offers "Start afresh" (below).

A passphrase that gives way to a new one stays as `db_passphrase.old.<n>` with its alias, and its Keystore key stays: the new
one gets a key under a new alias. Before that the whole file `pws_db_security_v2.xml` is copied to
`databases/unopened/pws_db_security_v2.<n>.xml`: over a file that was not read, Android writes as if it had been empty. The aliases named
in the copies are taken too, so the key of a copied passphrase is never replaced.

A database file that does not open is deleted only if its schema was never finished (`user_version = 0` with schema objects,
`discardHalfCreatedDatabase`); any other file stays.

The database and both passphrase files are excluded from Android backup and device transfer (`backup_rules.xml`,
`data_extraction_rules.xml`): the Keystore key does not leave the device. User data travels as a YAML copy made by
`PwsBackupAgent`, not encrypted by the app.

### "Start afresh"

Only by the user's decision, confirmed in a dialog. Offered at once when the passphrase is lost or the file cannot be read; when
Keystore does not answer — from the third launch in a row on which the user saw the failure; never when the disk is full. The order
(`DatabaseStartup.startAfresh`):

1. the safety copy is handed over to the pending restore and read back. It could not be → nothing else is done;
2. `pws.db-*`, then `pws.db` are renamed into `databases/unopened/moving/`, and the directory is renamed to `databases/unopened/<time>/`;
3. a new passphrase, under a new alias; the old one, its key and the copy of the file stay;
4. the startup from the beginning.

Nothing is deleted, and the app never reads `unopened/<time>/`. A move that was cut off is settled before the next opening
(`DatabaseFiles.settle`): `pws.db` still in its place → its side files come back, because without the `-wal` the last changes would be lost;
otherwise the move is finished.

### Safety copy of the user's data

`filesDir/user_data_safety_copy.yaml` (`SafetyCopy.kt`): the same YAML as every other copy — the database plus what still waits in the
pending restore — **not encrypted by the app**, readable only by the app itself (and by whoever has root or a debuggable build). It is written
after the user leaves the app and is read at a startup that finds no `pws.db` and when the user starts afresh. The app does not send it anywhere; it is not part of the
key/value cloud backup, and the system's device-to-device transfer takes it to a new phone (no rule excludes it). A copy that cannot be
read whole is kept as `user_data_safety_copy.unreadable-<versionCode>.yaml` before a new one takes its place.

---

## Legacy database files

Older versions and the RuStore fork used other file names (`DATABASE_PREV_NAMES` in `migrateDataFromPrevDatabase.kt`): plain
SQLite, and `pws.3.2.3.db` encrypted with the device passphrase: the present one is tried first, then v1. While v1 is there
and cannot be read, the file waits and no attempt is counted. At startup, before anything installs books, their user data is
copied into `pws.db`. A source file is not deleted: it is moved to `databases/legacy-migrated/` once everything has matched,
or after 5 attempts.

---

Last reviewed: 2026-12-24 (user data safety, stage 20.5)
