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
there is no `pws.db`** (an empty file is no database). A stored passphrase that is decrypted is used, database or not. Otherwise:

| Stored passphrase               | With a database                                                                    | Without one                                      |
|---------------------------------|------------------------------------------------------------------------------------|--------------------------------------------------|
| refused for good, or damaged    | v1 if it is readable, nothing is written; v1 there and not readable — **unavailable**; no v1 — **lost** | v1 if it is readable, else a new one; saved |
| Keystore has no such key        | v1 if it is readable, nothing is written, and if it does not open the database — **unavailable**; else **unavailable** | the same as above |
| any other error, 3 attempts     | **unavailable**                                                                    | the same as above                                |
| none                            | v1 if it is readable, saved if possible; v1 there and not readable — **unavailable**; no v1 — **lost** | the same as above          |
| the file was not read           | v1 if it is readable, nothing is written; else **unavailable**                     | the same as above                                |

Without a database, a new passphrase or v1 that could not be saved is not used: **unavailable**.

"Refused for good" is `AEADBadTagException` and `KeyPermanentlyInvalidatedException`; "no such key" is not, Android says so
after any error of Keystore: the stored passphrase stays the present one and is used again when its key is back. *Lost* and *unavailable* change nothing on the phone; the app shows "Your data could not be opened" with
"Try again" instead of its screens, and offers "Start afresh" (below).

A passphrase that gives way to another one stays as `db_passphrase.old.<n>` with its alias, and its Keystore key stays: the new
one gets a key under a new alias. Before that the whole file `pws_db_security_v2.xml` is copied to
`databases/unopened/pws_db_security_v2.<n>.xml`: over a file that was not read, Android writes as if it had been empty. The aliases named
in the copies are taken too, so the key of a copied passphrase is never replaced.

A database file that does not open is deleted only if its schema was never finished (`user_version = 0` with schema objects,
`discardHalfCreatedDatabase`); any other file stays.

The database and the passphrase files do not leave the device, because the Keystore key does not: see the table in
[Files of the app](#files-of-the-app-backup-and-device-transfer). User data leaves it as YAML that the app does not encrypt: the copy
that `PwsBackupAgent` gives to Android's cloud backup (written only when the database is ready, nothing that waits was left out and the
copy has a record of the user: an edited song, a favorite, a view or a tag of their own), a file the user exports, and — by the rules of device-to-device transfer —
the safety copy and the pending restore files.

### "Start afresh"

Only by the user's decision, confirmed in a dialog. Offered at once when the passphrase is lost or the file cannot be read; when
Keystore does not answer (or another error that may pass) — from the third launch in a row on which the user saw the failure; never
when the disk is full, and not while the safety copy is there and cannot be read now. The order (`DatabaseStartup.startAfresh`):

1. the safety copy, if there is one, is handed over to the pending restore and read back. It could not be → nothing else is done;
2. `pws.db-*`, then `pws.db` are renamed into `databases/unopened/moving/`, and the directory is renamed to `databases/unopened/<time>/`;
3. a new passphrase, under a new alias; the old one, its key and the copy of the file stay;
4. the startup from the beginning.

Nothing is deleted, and the app never reads `unopened/<time>/`. No version deletes a database that was set aside: `unopened/` and
`legacy-migrated/` stay until the app is uninstalled or its data is cleared, and take their room on the disk. A move that was cut off is settled before the next opening
(`DatabaseFiles.settle`): `pws.db` still in its place → its side files come back, because without the `-wal` the last changes would be lost;
otherwise the move is finished.

### Safety copy of the user's data

`filesDir/user_data_safety_copy.yaml` (`SafetyCopy.kt`): the same YAML as every other copy — the database plus what still waits in the
pending restore — **not encrypted by the app**, readable only by the app itself (and by whoever has root or a debuggable build). It is written
after the user leaves the app, at most once a minute, and is read at a startup that finds no `pws.db` and when the user starts
afresh. A copy without any record of the user does not replace one that has, or may have, some; an export that has left something out
does not replace any copy. Something is left out while the pending file cannot be read whole and while there is a
`pending_user_restore.unreadable-<N>.yaml`; the cloud copy keeps to the same rule. The app does not send it anywhere; it is not part of the key/value cloud backup, and no rule excludes it
from the system's device-to-device transfer to a new phone. A copy that cannot be read whole is kept as
`user_data_safety_copy.unreadable-<versionCode>.yaml` (the first one of a version) before a new one takes its place.
Locked by `SafetyCopyTest`.

---

## Files of the app: backup and device transfer

`res/xml/backup_rules.xml` (Android up to 11) and `res/xml/data_extraction_rules.xml` (Android 12+) exclude exactly the rows marked
`excluded`; `BackupRulesTest` compares them with this table and fails on a storage name of the code that no row knows. A new file gets
its row here first.

The rule: what cannot be of use on another phone is excluded — what only a key of this phone opens, and what describes such a file. All
that opens without a key is carried.

**Carried**: `yes` — the system takes the file (a full backup, device-to-device transfer); `excluded` — a rule in the XML files;
`with its directory` — lies inside an excluded directory; `never` — Android backs up neither the cache nor `no_backup`.
**Domain** is the one of the XML rules: `database` is the `databases/` directory, `sharedpref` — `shared_prefs/`, `file` — `filesDir`.

| Domain | Path | Whose, what it is | May it be deleted | Carried |
|---|---|---|---|---|
| database | `pws.db` `pws.db-journal` `pws.db-wal` `pws.db-shm` | the database, encrypted with the passphrase of this phone | no: the only copy of the user's data | excluded |
| database | `pws.3.2.3.db` `pws.3.2.3.db-journal` `pws.3.2.3.db-wal` `pws.3.2.3.db-shm` `pws.3.3.0.db` `pws.3.3.0.db-journal` `pws.3.3.0.db-wal` `pws.3.3.0.db-shm` | the databases of 3.2.x and of its release candidates rc.1 … rc.7 that wait to be migrated, encrypted with the same passphrase | no: not migrated yet | excluded |
| database | `pws.0.9.1.db` `pws.0.9.1.db-journal` `pws.0.9.1.db-wal` `pws.0.9.1.db-shm` `pws.1.1.0.db` `pws.1.1.0.db-journal` `pws.1.1.0.db-wal` `pws.1.1.0.db-shm` `pws.1.2.0.db` `pws.1.2.0.db-journal` `pws.1.2.0.db-wal` `pws.1.2.0.db-shm` `pws.1.8.0.db` `pws.1.8.0.db-journal` `pws.1.8.0.db-wal` `pws.1.8.0.db-shm` `pws.2.0.0.db` `pws.2.0.0.db-journal` `pws.2.0.0.db-wal` `pws.2.0.0.db-shm` `pws.2.3.0.db` `pws.2.3.0.db-journal` `pws.2.3.0.db-wal` `pws.2.3.0.db-shm` `pws.3.0.0.db` `pws.3.0.0.db-journal` `pws.3.0.0.db-wal` `pws.3.0.0.db-shm` | databases of older versions and of the RuStore fork that wait to be migrated, **plain SQLite** | no: not migrated yet | yes: they open without a key, and the new phone migrates them as this one would have |
| database | `legacy-migrated` | databases of older versions whose records have been handed over, and those given up after 5 attempts; the app reads only the encrypted ones that may never have been read (see below) | no: the app never deletes them | excluded |
| database | `unopened` | databases set aside by "Start afresh" and copies of the file of the passphrase; the app never reads them | no: the app never deletes them | excluded |
| database | `unopened/moving` | a database while it is being set aside | no | with its directory |
| database | `MetricsEvent.db` | RuStore SDK: its metrics | yes | yes |
| sharedpref | `pws_db_security_v2.xml` `pws_db_security_v2.xml.bak` | the passphrase, encrypted with a Keystore key (`.bak`: Android keeps it while the file is being written) | no | excluded |
| sharedpref | `pws_db_security.xml` `pws_db_security.xml.bak` | the passphrase of versions up to 3.2.x | no | excluded |
| sharedpref | `SecureLocalUserId.xml` `SecureLocalUserId.xml.bak` | RuStore Pay SDK: a user id, encrypted with a Keystore key of its own | by the SDK | excluded |
| sharedpref | `pws_seed_books.xml` `pws_seed_books.xml.bak` | which preinstalled books are already in `pws.db`; a database without a single one is seeded again whatever it says | yes, with the database | excluded |
| sharedpref | `pws_database_open.xml` | launches in a row on which the user saw that the database had not opened | yes | yes |
| sharedpref | `pws_legacy_migration.xml` `pws_legacy_migration.xml.bak` | the migration of older databases: attempts; which records of a database are already in `pws.db` or in the pending restore, and how many could not be read; which databases in quarantine have been looked at; which waits have been reported. On another phone the records are not there, and the file must be read whole | no: without it an old database in quarantine could bring back what the user has removed | excluded |
| sharedpref | `pws_donation.xml` | when the user was asked for a donation | yes | yes |
| sharedpref | `pws_telemetry.xml` | the user's answer about telemetry | no | yes |
| sharedpref | `pws_catalog_source.xml` | which mirror of the book catalog answered | yes | yes |
| sharedpref | `PublicCertificatePrefs.xml` `InstallIdentifierPrefs.xml` `metrics_sdk_sp.xml` | RuStore SDKs: certificates, an installation id, metrics | by the SDK | yes |
| file | `user_data_safety_copy.yaml` `user_data_safety_copy.yaml.tmp` `user_data_safety_copy.unreadable-*.yaml` | the user's data next to the database, plain YAML | no | yes: of use on a new phone |
| file | `pending_user_restore.yaml` `pending_user_restore.original.yaml` `pending_user_restore.original-next.yaml` `pending_user_restore.rest-next.yaml` `pending_user_restore.unreadable-*.yaml` `pending_user_restore.superseded-*.yaml` `pending_user_restore.*.tmp` `pending_user_restore.yaml.tmp` | the user's data that waits for its songs, and `original`, plain YAML | no, see `PendingRestore` | yes: of use on a new phone |
| file | `datastore/app-settings.preferences_pb` | the settings of the app | no | yes |
| file | `datastore/pws-app-preferences.preferences_pb` | the purchases of the RuStore build | no | yes |
| file | `profileInstalled` | AndroidX: the profile installer's mark | yes | yes |
| cache | `pws_backup_export_*.tmp` | an export on its way to the file the user picked | yes | never |
| cache | `books/*.tmp` | a book being downloaded | yes | never |
| no_backup | `appmetrica` | AppMetrica SDK: its databases and crash files | by the SDK | never |

About the exclusions:

- A `path` is taken literally: there are no wildcards, so every name is written out. An excluded directory is skipped with all that is
  in it. For a file in `database` Android adds `-journal` and `-wal` by itself, not `-shm`; the table names all of them. Seen in the
  classes of the framework, `FullBackup.BackupScheme` and `BackupAgent` of Android 14 and 17 (the Robolectric `android-all` jars).
- `legacy-migrated/` also holds plain SQLite files. They are excluded all the same: the app never reads them there, so on a new phone
  they would only be dead weight. What could not be read of a file given up on stays on the old phone alone.
- The names of the SDK files are read from their classes (RuStore Pay 11.1.0, AppMetrica 8.5.1), not seen on a device.
- The key/value cloud backup is not touched by these rules: it sends only the YAML that `PwsBackupAgent.onBackup` writes. The rules
  are read by `onFullBackup` and by the restore of a full backup, and the agent overrides neither. Whether device-to-device transfer of
  an app with a key/value agent runs `onFullBackup` is **not checked on a device**.

---

## Legacy database files

Older versions and the RuStore fork used other file names (`DATABASE_PREV_NAMES` in `migrateDataFromPrevDatabase.kt`): plain
SQLite, and `pws.3.2.3.db` (`pws.3.3.0.db` in 3.2.0-rc.1 … rc.7) encrypted with the device passphrase: the present one is tried
first, then v1. While v1 is there and cannot be read, the file waits and no attempt is counted; if v1 is gone for good, it waits for
good, and the error `legacy_migration_waiting_for_key` is sent once per version of the app. The files are read newest first. The
migration runs at startup, before anything installs books:

1. the books of the old database go into `pws.db`, if it has none;
2. the user's records — edited songs, favorites, history, tags — are written into the pending restore (`PendingRestore.add`, plain
   YAML). What waits there already is newer and wins;
3. the file is moved to `databases/legacy-migrated/`, never deleted; a name that is taken there is not written over, the file goes to
   `<name>.2`, `<name>.3`… Only after 2: from now on it is not migrated again;
4. the records of the songs that are here are applied before the first screen, the others when their books are installed or updated. The phone is
   right where it already has something (`RestorePolicy.KeepExisting`).

| What fails | What happens |
|---|---|
| the disk is full, in 1 or 2 | the file stays, no attempt is counted, the next launch tries again |
| the file does not open, a kind of records cannot be read | the other kinds go on to 2, once; the file stays; after 5 attempts it goes to `legacy-migrated/` |
| a record cannot be read (a blank text, an unknown color or time format) | the others go on to 2, the file goes on to 3; the number of such records is reported by kind (`legacy_records_skipped`), and the result is not `complete` |
| the process dies at every attempt | the sixth launch moves the file to `legacy-migrated/` without reading it |
| 3 | `pws_legacy_migration` remembers that the records have been handed over; later launches only try to move the file |
| the process dies before 3 | the next launch does 2 again: nothing has been applied yet, so nothing removed comes back |

Attempts are counted under `attempts-v2:<name>`. Versions up to 3.8.1 counted under `attempts:<name>` also the runs that had left some
records without a song; that number is not read.

### Encrypted databases that were given up unread

Versions 3.3.0 – 3.8.1 made a new passphrase when v1 was not read at their first launch, tried `pws.3.2.3.db` with it five times
and moved it to `legacy-migrated/`. Such a file does not open with the present passphrase and opens with v1: it is migrated, from
where it is, by the same way (`LegacyQuarantine.kt`). Nothing else is brought back:

- a file that opens with the present passphrase is marked as read for good; so is one that has been read before it was moved;
- after "Start afresh" the present passphrase is another one and tells nothing about the past: if `unopened/` holds a database, no
  file in quarantine is looked at;
- a file is looked at once per version of the app, marked before it is opened, so that one that takes the process down does it
  once. Not marked: v1 cannot be read now, the records could not be written, the disk is full.

What the user has removed from the app and has never come from that file may come back with it, e.g. a favorite added again by
hand and removed: the app does not know what the unread file holds.

---

Last reviewed: 2026-12-24 (user data safety, stage 23.2)
