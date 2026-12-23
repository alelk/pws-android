# Local directories — what is where, what travels, what never leaves

The database is one file among several the app owns. Each directory has an answer to four
questions: *is it the user's data or the app's?*, *does the user-facing backup include it?*, *may
the OS copy it to another device?*, *may the app itself ever delete it?*. Write the table once and
make a test hold it.

## A typical layout (`filesDir` = the app's private directory)

| Path                                 | What                                                                                                        | In the user backup                                   | OS device transfer                    | App may delete                                         |
|--------------------------------------|-------------------------------------------------------------------------------------------------------------|------------------------------------------------------|---------------------------------------|--------------------------------------------------------|
| `app.db`, `app.db-wal`, `app.db-shm` | the data; journal files are part of it                                                                      | as rows, through the export format (never as a file) | **yes**, all three                    | **never**                                              |
| `attachments/`                       | user files referenced by rows (content-addressed names)                                                     | full backups yes; light backups rows only            | yes                                   | only orphans, after the rows are gone (row, then file) |
| `backups/`                           | the user-facing backup files the app wrote                                                                  | —                                                    | yes (they are the user's)             | automatic ones by rotation; manual ones never          |
| `datastore/`                         | preferences, device state, entitlement cache (keys pinned by [`format-locks`](../../format-locks/SKILL.md)) | settings as values, not as the file                  | yes, **except** files holding secrets | no                                                     |
| `datastore/cloud.preferences_pb`     | a cloud-service auth token                                                                                  | no                                                   | **no**                                | on "disconnect"                                        |
| `db-snapshots/`                      | pre-migration snapshots ([reference](pre-migration-snapshot.md))                                            | **no**                                               | **no**                                | by retention (`SNAPSHOTS_KEPT`)                        |
| `diagnostics/`                       | local log ring, crash/ANR reports written on device, shared only by the user                                | no                                                   | no                                    | ring rotation, N newest reports                        |
| `cache/shared/`, `cache/camera/`     | temp files handed to system dialogs                                                                         | no                                                   | no                                    | at startup                                             |

Two rows deserve emphasis. The **snapshot directory is excluded everywhere**: not a backup, not
transferable, not restorable — its absence from the OS transfer manifest is a small, checkable proof
that the app treats it as internal. The **diagnostics directory** is local-only by design: the crash
handler writes a file, the next launch offers a review-and-share sheet, nothing is ever sent by the
app, and the content is scrubbed of the personal fields the app knows about (a test searches the
report for them). That discipline is privacy, not storage, and belongs in its own skill; it is
listed here only because it is one more directory with a clear answer to the four questions.

## Android: the OS has its own backup opinion

Independently of anything the app's backup code does, Android copies app data off the device
through two mechanisms declared in the manifest: cloud **auto-backup** and **device-to-device
transfer** (API 31+, via `android:dataExtractionRules`; before 31, `android:fullBackupContent`
covers both). Their include/exclude lists are XML resources that nobody reads after the first week —
and they must agree with the table above, or:

- a secret travels (a token restored onto a stranger's device after a transfer),
- or the user's data does **not** travel (database excluded, `-wal` forgotten, so the new phone
  gets a file missing its last transactions, or nothing at all),
- or an internal artefact travels and is mistaken for data.

Decide per mechanism. The evidence project: cloud auto-backup gets **nothing** (the app has its own
backup format and a privacy promise); device transfer gets `app.db` + `-wal` + `-shm`,
`attachments/`, `backups/`, `datastore/` **minus** the token file; `db-snapshots/` and
`diagnostics/` are not listed. A transferred database at an older schema is safe precisely because
the opening point snapshots and migrates it like any other upgrade.

Lock it with a fitness test that parses the XML directly (`DocumentBuilderFactory`), asserts the
manifest attributes (`allowBackup`, `dataExtractionRules`, `fullBackupContent`), and compares the
`include`/`exclude` rule sets of `<cloud-backup>`, `<device-transfer>` and `<full-backup-content>`
**by exact equality** with the lists derived from the table (`domain:path` pairs). The generalised
shape of that test is in [`architecture-fitness-tests`](../../architecture-fitness-tests/SKILL.md);
keep the expected lists next to the directory constants the app uses, so adding a directory forces
the question "does it travel?" in the same diff.

Evidence: `DataTransferRulesTest` (JVM, parses the shell's manifest and both XML files; cloud =
exclude all; transfer = database + journals + attachments + backups + datastore, exclude the token;
`fullBackupContent` = exclude all).

## Paths come from the shell, names from one place

The data module does not know where files live; the shell passes absolute paths (`filesDir`). But
the **names** (`app.db`, `db-snapshots`, `backups`, `attachments`, the journal suffixes) are
constants in one place, read by the factory, the safe-mode file helper, the backup storage and the
transfer-rules test. A second spelling of a directory name is how a test ends up asserting the
wrong directory.
