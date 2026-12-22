---
name: room-local-persistence
description: Use when an Android / Kotlin Multiplatform client app keeps its data in an embedded database — Room / SQLite (androidx.room3 or androidx.room KMP, BundledSQLiteDriver) or similar — with no server copy, so the one file on the device IS the user's data. Covers the single opening point that reads PRAGMA user_version with a bare connection before the ORM, a byte-level pre-migration snapshot of db + -wal + -shm (internal, never a backup) restored on a failed migration, eager open (failures are outcomes, not crash loops), a closed append-only schema freeze (SHA-256 of exported N.json + identityHash) proven by building each frozen version with MigrationTestHelper, migrating and opening through the production factory, no fallbackToDestructiveMigration, never silently recreate (NewerVersion vs Unreadable), a safe mode with "save the data file" and "try again", and Android dataExtractionRules matching the private-directory table. Apply after kmp-architecture; pair with format-locks and backup-restore-drill.
metadata:
  version: "1.0.0"
  requires: "kotlin-project-layout, kmp-architecture, architecture-fitness-tests, kotlin-testing-strategy"
  project-types: "android-app, kmp-client, offline-first-app, desktop-app-with-embedded-db"
---

# Room / Local Persistence

## When to use

- Adding Room (or SQLDelight, raw SQLite) to a client app that has **no server copy** of the data.
- Shipping the first release of such an app (the day the schema freezes), or any later schema change.
- Writing the code that opens the database at startup, the splash/safe-mode flow, or a worker /
  widget / deep link that needs the database.
- Deciding what the OS may copy off the device and what the app's own backup contains.
- Not for: a server's PostgreSQL ([`exposed-postgres`](../exposed-postgres/SKILL.md)); the format
  of the user's export/backup file ([`backup-restore-drill`](../backup-restore-drill/SKILL.md),
  client-side variant); the string keys/values the store holds ([`format-locks`](../format-locks/SKILL.md)).

## Why the server rules do not carry over

A server database has dumps, a "before" snapshot per deploy, a migration history table and an
operator. The file in `files/app.db` has none of those: the user's export is written by code that
only understands the **current** schema (so it cannot run before a migration), the ORM checks a
schema fingerprint and reports any mismatch as corruption, and the standard remedies — destructive
fallback, delete-and-recreate, "reinstall the app" — each delete the only copy. Every rule below
exists because one of those remedies was the default somewhere.

## The opening order

```
Application.onCreate (off main thread)  ──►  DatabaseFactory.open(path, builder)      ← the ONLY build()
  bare connection: PRAGMA user_version
    ├─ no file            ─► build() creates schema                         ─► Opened(snapshot = null)
    ├─ > SCHEMA_VERSION   ─► NewerVersion(file, supported)   file untouched, no snapshot
    ├─ < SCHEMA_VERSION   ─► wal_checkpoint(TRUNCATE) ─► copy db,-wal,-shm ─► db-snapshots/<instant>-v<N>/ (keep 2)
    │                        ─► build() + one read (migrate + identity check)
    │                              ├─ ok   ─► Opened(snapshot = dir)        then the user-facing backup resumes
    │                              └─ fail ─► restore bytes from dir       ─► Unreadable(restoredFrom = dir)
    └─ == SCHEMA_VERSION  ─► build() + one read                             ─► Opened | Unreadable(null)
shell: Opened → Ready(graph) → normal UI · NewerVersion | Unreadable → Failed → safe mode [Save the data file] [Try again]
```

## What this skill provides

| Piece                                                                         | Template                                                                                                                           |
|-------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------|
| Gradle: Room plugin, schema export, KSP per target, bundled SQLite            | [`templates/db/build.gradle.kts.snippet`](templates/db/build.gradle.kts.snippet)                                                   |
| `SCHEMA_VERSION`, `@Database(exportSchema = true)`, `MIGRATIONS` in one place | [`templates/db/AppDatabase.kt`](templates/db/AppDatabase.kt)                                                                       |
| Per-target unbuilt builders                                                   | [`AppDatabaseBuilder.android.kt`](templates/db/AppDatabaseBuilder.android.kt), [`.jvm.kt`](templates/db/AppDatabaseBuilder.jvm.kt) |
| The single opening point: version read, snapshot, eager open, restore         | [`templates/db/DatabaseFactory.kt`](templates/db/DatabaseFactory.kt) + [`DatabaseFiles.kt`](templates/db/DatabaseFiles.kt)         |
| Snapshot order on real SQLite (7 cases)                                       | [`templates/db-test/PreMigrationSnapshotTest.kt`](templates/db-test/PreMigrationSnapshotTest.kt)                                   |
| Closed `FROZEN` registry (SHA-256 + identityHash)                             | [`templates/db-test/SchemaFreezeTest.kt`](templates/db-test/SchemaFreezeTest.kt)                                                   |
| Build each frozen version → migrate → validate → open through the factory     | [`templates/db-test/OpenFrozenSchemaTest.kt`](templates/db-test/OpenFrozenSchemaTest.kt)                                           |
| Source scan: no destructive fallback, one opener                              | [`templates/db-test/NoDestructiveMigrationTest.kt`](templates/db-test/NoDestructiveMigrationTest.kt)                               |
| Test helpers (`schemas/`, hashes, v-N file builder)                           | [`templates/db-test/SchemaFiles.kt`](templates/db-test/SchemaFiles.kt)                                                             |
| `DatabaseOpenError` (domain), `AppGraph` automaton + outcome mapping (DI)     | [`templates/shell/DatabaseOpenError.kt`](templates/shell/DatabaseOpenError.kt), [`AppGraph.kt`](templates/shell/AppGraph.kt)       |
| Safe-mode files: ZIP of db + journals, latest backup                          | [`templates/shell/SafeModeFiles.kt`](templates/shell/SafeModeFiles.kt)                                                             |

## Hard rules

- ✅ **One door.** `build()` on a `RoomDatabase.Builder` is called in exactly one function; per-target
  code returns an *unbuilt* builder; workers, widgets and tests go through the same door. *Mine:* a
  second opener skips the version check and the snapshot, and the first migration it triggers runs
  unprotected. *Lock:* source scan for `databaseBuilder(` / `.build()` outside the factory.
- ✅ **Read the file's version with a bare connection before the ORM.** `PRAGMA user_version` through
  the raw driver works on a file the current code cannot otherwise understand — that is the point.
- ✅ **Snapshot before migrating; no snapshot, no migration.** `0 < version < current` →
  `wal_checkpoint(TRUNCATE)`, copy `db` + `-wal` + `-shm` byte for byte into
  `db-snapshots/<instant>-v<N>/`, keep the newest `SNAPSHOTS_KEPT`, *then* build. A failed migration
  puts every file back and returns `Unreadable(restoredFrom)`. *Mine:* the user-facing backup is written
  by code that only knows the new schema, so it cannot exist before the migration; "use the last
  daily backup" loses a day and protects nobody with backups off. *Lock:* `PreMigrationSnapshotTest`
  on real SQLite. *Evidence:* the decision record choosing this over the periodic backup; a device
  check of a `SCHEMA_VERSION + 1` test build producing a byte-identical snapshot.
  → [`references/pre-migration-snapshot.md`](references/pre-migration-snapshot.md)
- ❌ **The snapshot is never a backup.** Not listed, not uploaded, not accepted by restore or import,
  not in OS transfer rules. *Mine:* a second "backup format" that the import path cannot read, or a
  half-state file re-entering through a restore.
- ✅ **Open eagerly inside the factory.** One read right after `build()`, so migration and the
  identity check fail *there*, as an outcome. *Mine:* Room opens lazily; the first DAO call in a
  ViewModel throws and the app crash-loops before any recovery screen can appear.
- ❌ **Never `fallbackToDestructiveMigration*`, never delete-and-recreate on an open failure.** On a
  single-copy store this is permanent loss presented as a fresh install. *Lock:*
  `NoDestructiveMigrationTest`, `KNOWN_VIOLATIONS` empty, floor per scanned module.
- ✅ **Two failure shapes, two messages, file untouched in both.** `NewerVersion` (file's version
  above this build's: "update the app") and `Unreadable` (corrupt / identity mismatch / failed
  migration: "cannot be read"). *Mine:* a newer file shown as "corrupted" sends the user to reinstall
  a perfectly good database. *Lock:* `PreMigrationSnapshotTest` cases 3–4 (bytes unchanged).
- ✅ **Safe mode = save the data file + try again.** A screen without the DI graph: "Save the data
  file" (ZIP of `db` + `-wal` + `-shm` as-is, streamed, system "Save as"); "Try again" re-runs the same
  opening path in process and, on success, the normal UI resumes without recreating the activity or
  the process. Optional: save the latest backup (never a snapshot), send a diagnostics report (never
  the database file). *Lock:* `AppGraphTest` (JVM automaton) + the device checklist.
  *Evidence:* device checklist with exactly these two actions for both shapes.
  → [`references/safe-mode-recovery.md`](references/safe-mode-recovery.md)
- ✅ **Opening runs off the main thread; screen-less entry points wait or skip.** Splash while
  `Opening`; worker / widget / deep link `awaitReady() ?: return`. *Mine:* a worker that opens its
  own handle "because the graph is not ready" is a second door.
- ✅ **Every shipped schema version is frozen as a (SHA-256 of `N.json`, `identityHash`) pair in a
  closed, append-only map.** Floors: exports non-empty, `max == SCHEMA_VERSION`, every version below
  current frozen. *Mine:* editing an entity of a shipped version silently rewrites the export; on
  every user's device the next launch fails the integrity check against their only copy. *Lock:*
  `SchemaFreezeTest`. → [`references/schema-freeze.md`](references/schema-freeze.md)
- ✅ **The freeze is proven by migrating and opening, not by hashing alone.** For each exported
  version: `MigrationTestHelper.createDatabase(N)` → `runMigrationsAndValidate(current, MIGRATIONS)`
  → `DatabaseFactory.open` (identity check against compiled entities) → one DAO read. `MIGRATIONS`
  lives in main code and is the list the factory ships. *Mine:* hashes equal, migration list
  incomplete or a step that builds a table unlike the entity. *Lock:* `OpenFrozenSchemaTest`.
  *Evidence:* both tests in a shipped app; version 1 frozen, unfrozen once before release for a
  composite-FK change, re-frozen with a dated comment.
- ✅ **After the freeze, a change is N+1 + `Migration(N, N+1)` + chain test green + (data moves) a
  sample-file test — in one diff.** New columns nullable or `NOT NULL DEFAULT`; rebuilds are written
  decisions; a migration never changes the meaning of stored values. Before the first release the
  schema is a baseline edited in place ([`pre-deploy-schema-policy`](../pre-deploy-schema-policy/SKILL.md)).
- ✅ **One `SCHEMA_VERSION` constant** for `@Database`, the factory and the backup manifest; **one
  SQLite build** (bundled driver) on device and in JVM tests. *Mine:* a migration green on the JVM's
  SQLite and red on an older device SQLite (`DROP COLUMN`, strict tables).
- ✅ **A directory table, and the OS agrees with it.** For each private directory: in the user
  backup? may the OS transfer it? may the app delete it? On Android `dataExtractionRules` /
  `fullBackupContent` are parsed by a test and compared by exact equality with that table; the
  snapshot directory and secrets are excluded. *Mine:* a token transferred to the next owner, or a
  database transferred without its `-wal`. *Lock:* an XML-parsing fitness test
  ([`architecture-fitness-tests`](../architecture-fitness-tests/SKILL.md)).
  → [`references/local-directories.md`](references/local-directories.md)
- ✅ **Stored keys are a format.** Enum keys in columns and preference keys are frozen by
  [`format-locks`](../format-locks/SKILL.md) (local-key variant), not here.

## References (load on demand)

- [`references/pre-migration-snapshot.md`](references/pre-migration-snapshot.md) — why the user backup cannot do it, the
  snapshot's properties, eager open, the seven proofs, variants.
- [`references/schema-freeze.md`](references/schema-freeze.md) — the registry, the chain test, the destructive-fallback
  scan, SQLite step rules, baseline before release.
- [`references/safe-mode-recovery.md`](references/safe-mode-recovery.md) — the two shapes, the two actions, the graph
  automaton, proving it.
- [`references/local-directories.md`](references/local-directories.md) — the directory table, Android transfer rules and
  their test, names in one place.

## Variants / open decisions

- **Room 2.7 KMP vs Room 3.** Templates use `androidx.room3.*`; with 2.7 the package is `androidx.room`
  and the Gradle block `room { }`; the API shape (`setDriver`, `useReaderConnection`,
  `MigrationTestHelper`) is the same.
- **SQLDelight / raw SQLite.** No identity hash: freeze the generated schema SQL per version instead
  and keep the chain test (apply migrations to a file created at N; compare `sqlite_master`).
- **Snapshots kept.** Two in the evidence; more if migrations are frequent and files small.
- **Freeze before release.** `FROZEN` empty until release day (template default) or pinned from day
  one with conscious re-pins — decide and write it in the plan.
- **Cloud auto-backup.** All-or-nothing is the simplest honest answer; include-lists need the same
  test discipline as transfer.
- **Desktop target.** Same module and factory; `filesDir` becomes a per-user app directory.

## Related

- [`format-locks`](../format-locks/SKILL.md) — local-key variant: `enum-keys.txt` ratchet, pinned settings-store keys.
- [`backup-restore-drill`](../backup-restore-drill/SKILL.md) — client-side variant: `format_version` +
  `min_reader_version`, unknown enum = "update the app".
- [`exposed-postgres`](../exposed-postgres/SKILL.md) — the server sibling (Flyway as provisioning, schema rules against
  `pg_catalog`).
- [`pre-deploy-schema-policy`](../pre-deploy-schema-policy/SKILL.md) — baseline before the first deploy, versioned only
  after.
- [`architecture-fitness-tests`](../architecture-fitness-tests/SKILL.md) — ratchets, floors, source scans, the XML-rules
  test shape.
- [`kmp-architecture`](../kmp-architecture/SKILL.md) — commonMain purity (`DatabaseFiles` expect/actual), JVM tests.
- [`android-release-build`](../android-release-build/SKILL.md) — the release build the device checks run on; R8 keep
  rules for Room.
- [`the-mine-and-locks`](../the-mine-and-locks/SKILL.md) — writing these locks first and proving each red.

## Apply this skill

Step-by-step → [`USAGE.md`](USAGE.md). Verify → [`checklists/local-db-checklist.md`](checklists/local-db-checklist.md)
(build-time rules and the device-level manual section).
