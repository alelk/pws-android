# The pre-migration snapshot

## Why a user-facing backup cannot do this job

A client app's export/backup (archive + manifest, JSON, CSV) is written by code that understands the
**current** schema. On the first launch of a build that carries schema N+1, the file on disk is still
at N; the new backup code cannot read N (its DAOs are N+1, its mapping is N+1), and the only code that
could — build N — is gone. So "take a backup before migrating" is literally impossible through the
normal path: the backup resumes only *after* a successful migration, when the new code can read the
rows again. This is the whole reason a second, separate mechanism exists.

The alternative that gets proposed every time — "rely on the latest periodic backup" — was
evaluated and rejected: it loses up to one full period of entries, and a user who turned
automatic backups off (or never had space / permission for them) has no protection at all.
A failed migration on such a device is the end of their data.

Evidence: a project decision record choosing a byte-level file snapshot over "rely on the daily
backup", with exactly these two arguments; the device check of a test build with the schema version
bumped producing a byte-identical snapshot of the previous file.

## What the snapshot is

A **byte-for-byte copy of the database file and its journal files**, taken by the single opening
point, with a bare SQLite connection, **before** the ORM touches the file. It needs no knowledge of
either schema: bytes in, bytes out. It is a *service artefact*, not a backup format:

| Property             | Value                                                                                                                | Why                                                                                                     |
|----------------------|----------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------|
| Trigger              | `file is non-empty and 0 <= PRAGMA user_version < SCHEMA_VERSION`                                                    | an upgrade or a non-empty version-0 file takes one; an empty file and an equal version take none        |
| Content              | `<name>.db`, `<name>.db-wal`, `<name>.db-shm` (those that exist)                                                     | without the WAL the main file may lack the last transactions                                            |
| Before copying       | `PRAGMA wal_checkpoint(TRUNCATE)`                                                                                    | fold the WAL into the file; a copy taken mid-checkpoint can be inconsistent                             |
| Location             | `db-snapshots/<instant>-v<fileVersion>/` next to the database, inside the app's private files                        | sorts as time; the version in the name says which build wrote the file                                  |
| Retention            | the `SNAPSHOTS_KEPT` newest directories (2 in the evidence)                                                          | bounded disk; the previous migration's copy is still there if the second one fails                      |
| Visibility           | **none** — not in the backup list, not uploaded, not restorable by the app, not in OS transfer rules                 | the user's backup format stays the one format; a half-state file never re-enters through a restore flow |
| On migration failure | every file put back exactly as copied, a journal absent then is absent now; outcome `Unreadable(restoredFrom = dir)` | the file is as the old build left it; the data waits for a fixed build                                  |
| On success           | directory kept per retention; the normal user-facing backup runs next (`before-migration` reason)                    | the new code can read the rows again                                                                    |

Keep the snapshot out of the user's sight on purpose: the moment it is listed as "a backup", someone
will restore it through the import path (which expects the app's archive format), or sync it to a
cloud, or ask why there are two kinds of backup. Its only consumer is the opening point itself and
a support engineer with `adb`.

## Where it sits in the opening order

```
read PRAGMA user_version with a bare connection            (no ORM code involved)
  ├─ 0           → no file yet: build() creates the schema
  ├─ > current   → NewerVersion  (file untouched; no snapshot — nothing to migrate)
  ├─ < current   → wal_checkpoint(TRUNCATE) → copy db,-wal,-shm → rotate → build() + first read
  │                   ├─ ok   → Opened(snapshot = dir)
  │                   └─ fail → restore from dir → Unreadable(restoredFrom = dir)
  └─ == current  → build() + first read (identity check) → Opened | Unreadable(restoredFrom = null)
```

Reading the version and copying are synchronous file operations; if *they* fail (no space, I/O
error) the outcome is `Unreadable` with `restoredFrom = null` and the file is exactly as it was —
the migration never started. **No snapshot, no migration** is the invariant.

## Open the database eagerly

Room opens lazily: `build()` returns without touching the file; the migration and the identity-hash
check run on the first query — typically from a ViewModel on the first screen, as an exception,
which makes the app crash-loop with the user unable to reach any recovery action. The factory
therefore issues one read (`PRAGMA user_version` through the ORM's reader connection) right after
`build()`, so that every failure becomes the `Unreadable` outcome of the opening point and the
shell can show safe mode. On failure the half-opened database is closed before rethrowing.

## Proving it (on the JVM, in `./gradlew build`)

There is no shipped version 2 while version 1 is the only one, and you should not invent one in the
repository just to test the order. The factory therefore exposes `openFile(path, schemaVersion,
clock, open)` (`internal`): the test passes `schemaVersion = 2` and an `open` lambda made of
bare-driver statements (`ALTER TABLE … ADD COLUMN`, `PRAGMA user_version = 2`) — a stand-in
migration — and asserts (template [`PreMigrationSnapshotTest.kt`](../templates/db-test/PreMigrationSnapshotTest.kt)):

1. v1 file, "v2 app": `db-snapshots/<instant>-v1/app.db` equals the bytes before; file now at v2.
2. the lambda throws after writing: file bytes equal the bytes before, `user_version` back to 1,
   no `-wal` left, outcome `Unreadable(restoredFrom != null)`.
3. `user_version = 7`: `NewerVersion(7, SCHEMA_VERSION)`, bytes untouched, no snapshot directory.
4. a text file: `Unreadable(restoredFrom = null)`, bytes untouched.
5. no file: `Opened(snapshot = null)`; open again at the same version: still no snapshot directory.
6. the real Room open of a v1 file under `schemaVersion = 2`: snapshot first, then rows readable.
7. four openings with a ticking clock leave exactly `SNAPSHOTS_KEPT` directories, the newest ones.

Build the v1 file with the engine's own harness (`MigrationTestHelper.createDatabase(1)` from the
committed `1.json`) and fill rows over the bare connection — never with the current DAOs, which
know only the current shape. A fixed `Clock` is injected so the directory name is asserted exactly.

Then once on a device: install the release build with data, install a test build with
`SCHEMA_VERSION + 1` over it, confirm `files/db-snapshots/<instant>-v<N>/` holds a byte-identical
copy (`adb pull`, compare). WAL on Android is the point of that check — the JVM test cannot prove
the device's journal mode.

## Variants

- **Two-file engines without WAL** (rollback journal): copy `<name>.db` and `<name>.db-journal`;
  the checkpoint step becomes a no-op.
- **Encrypted databases** (SQLCipher): the snapshot is still bytes; the key is not in the snapshot.
- **Very large files, little space**: check free space ≥ file size before copying; a failed copy
  is `Unreadable` *without* migrating — never "skip the snapshot and migrate anyway".
- **Desktop/JVM targets** with the same module: identical code; only the path differs.
