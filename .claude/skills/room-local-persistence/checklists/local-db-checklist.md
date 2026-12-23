# Room / Local Persistence Checklist

## Setup (once)

- [ ] Room Gradle plugin with `schemaDirectory`; `exportSchema = true`; `schemas/` committed.
- [ ] KSP per target (`kspAndroid`, `kspJvm`); bundled SQLite driver set in the factory for every target.
- [ ] One `SCHEMA_VERSION` constant: `@Database(version)`, the factory, the backup manifest.
- [ ] `MIGRATIONS` list in main code next to `AppDatabase`; the factory and the chain test use the same list.
- [ ] Exactly one `build()` on a `RoomDatabase.Builder` — in `DatabaseFactory.open`; per-target
      `appDatabaseBuilder` returns an unbuilt builder; a scan forbids other openers.
- [ ] `NoDestructiveMigrationTest`: `fallbackToDestructiveMigration*` nowhere in production code; floors per module.
- [ ] Directory table written (data / backup / OS transfer / may delete); names are constants in one place.

## Opening point

- [ ] Reads `PRAGMA user_version` with a bare connection **before** the ORM.
- [ ] `fileVersion > SCHEMA_VERSION` → `NewerVersion`; file untouched; no snapshot.
- [ ] `0 < fileVersion < SCHEMA_VERSION` → `wal_checkpoint(TRUNCATE)`, copy db + `-wal` + `-shm` into
      `db-snapshots/<instant>-v<N>/`, rotate to `SNAPSHOTS_KEPT`, **then** `build()`.
- [ ] Migration/open failure → files restored byte for byte → `Unreadable(restoredFrom = dir)`; nothing deleted.
- [ ] Database opened eagerly (one read) inside the factory; half-open database closed on failure.
- [ ] `CancellationException` rethrown; any other exception → outcome, never a startup crash.
- [ ] Opening runs off the main thread; splash while `Opening`; worker/widget/deep link `awaitReady()` and skip on `null`.

## Schema freeze

- [ ] `FROZEN` map: every shipped version → (SHA-256 of `N.json`, `identityHash`); append-only; dates in comments.
- [ ] `SchemaFreezeTest` floors: exports non-empty, `max == SCHEMA_VERSION`, every version < current frozen.
- [ ] `OpenFrozenSchemaTest`: per exported version `createDatabase(N)` → `runMigrationsAndValidate(current, MIGRATIONS)`
      → `DatabaseFactory.open` → one DAO read → `user_version == current`.
- [ ] A migration that moves data has a sample-file test (`db/v<N>-sample.db` → expected JSON).
- [ ] New columns nullable or `NOT NULL DEFAULT`; rebuilds written down as decisions; meaning of stored values unchanged.
- [ ] Before first release: baseline edited in place, **not** in `FROZEN`; on release day the pair is pinned and testers reinstall once.
- [ ] Enum keys and preference keys pinned per [`format-locks`](../../format-locks/SKILL.md).

## Safe mode

- [ ] `DatabaseOpenError.NewerVersion` and `.Unreadable` have **different** messages; neither suggests reinstalling.
- [ ] "Save the data file": ZIP of db + `-wal` + `-shm` as-is, streamed, via system "Save as"; temp file deleted after.
- [ ] "Try again": `graph.retry()` only from `Failed`; success resumes normal UI without recreating activity/process.
- [ ] Optional: "Save the latest backup" (never a snapshot); "Send a report" without the database file.
- [ ] Safe mode holds no DI graph and writes nothing to the database file.
- [ ] `AppGraphTest` on the JVM: `Opening→Ready` once; `Opening→Failed`; `retry` only from `Failed`; exception → `Failed`.

## Android OS transfer (if applicable)

- [ ] Manifest: `allowBackup`, `dataExtractionRules`, `fullBackupContent` set deliberately.
- [ ] Transfer includes db + journals + attachments + backups + datastore; excludes secrets, `db-snapshots/`, `diagnostics/`.
- [ ] Cloud auto-backup decided (all-or-nothing is simplest) and locked.
- [ ] A test parses the XML and compares rule sets by exact equality with the directory table.

## On a device — manual, once per release that touches the schema or the shell

Prerequisite: a build with real-looking data installed (not a fresh install).

- [ ] **Snapshot.** Install a test build with `SCHEMA_VERSION + 1` over it. `adb pull`
      `files/db-snapshots/<instant>-v<N>/` — the `.db` copy is byte-identical to the file pulled
      before the update (`cmp`); the app opened normally; a `before-migration` user backup followed.
- [ ] **Newer file.** Replace `app.db` with one at `user_version = SCHEMA_VERSION + 6`
      (`adb shell` + `sqlite3`, or push a prepared file). Launch: the "needs a newer version" screen;
      `adb pull` shows the file byte-identical; no `db-snapshots/` entry was created.
- [ ] **Unreadable file.** Replace `app.db` with a text file. Launch: the "cannot be read" screen;
      "Save the data file" produces a ZIP whose entries are the three database files as present;
      the system dialog survives a rotation.
- [ ] **Try again.** Push the good file back (all three files), tap "Try again": the normal UI
      appears **without** the activity being recreated (no splash flash, no process restart in
      `adb logcat`).
- [ ] **Transfer.** (If OS transfer is enabled.) `adb backup`/device-to-device dry run or
      `bmgr` on a debug build: the listed files match the directory table; the token file and
      `db-snapshots/` are absent.
