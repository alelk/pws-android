# Usage — Room / Local Persistence

Prerequisites: module layout per [`kotlin-project-layout`](../kotlin-project-layout/SKILL.md)
(convention plugins, one gate `./gradlew build`), targets per
[`kmp-architecture`](../kmp-architecture/SKILL.md) (android + jvm; tests on the JVM), fitness-test
conventions per [`architecture-fitness-tests`](../architecture-fitness-tests/SKILL.md).

## 1. The data module

```bash
cp <skill>/templates/db/build.gradle.kts.snippet          data/db/build.gradle.kts      # or convention plugin app.kmp.room
cp <skill>/templates/db/AppDatabase.kt                    data/db/src/commonMain/kotlin/<pkg>/data/db/
cp <skill>/templates/db/DatabaseFactory.kt                data/db/src/commonMain/kotlin/<pkg>/data/db/
cp <skill>/templates/db/DatabaseFiles.kt                  data/db/src/commonMain/kotlin/<pkg>/data/db/   # + jvmCommonMain actuals
cp <skill>/templates/db/AppDatabaseBuilder.android.kt     data/db/src/androidMain/kotlin/<pkg>/data/db/AppDatabaseBuilder.kt
cp <skill>/templates/db/AppDatabaseBuilder.jvm.kt         data/db/src/jvmMain/kotlin/<pkg>/data/db/AppDatabaseBuilder.kt
```

Write entities and DAOs; keep `SCHEMA_VERSION = 1` and `MIGRATIONS = emptyList()` until the first
release. Build once so KSP exports `schemas/<FQN>/1.json`; commit it.

## 2. The tests that make the rules real

```bash
cp <skill>/templates/db-test/*.kt   data/db/src/jvmTest/kotlin/<pkg>/data/db/{migration,architecture}/
```

- `PreMigrationSnapshotTest`: adapt `fillV1Sample()` to one real table of your v1 schema (bare SQL,
  not DAOs) and the DAO read in the "Room opens a v1 file" case.
- `OpenFrozenSchemaTest`: pick one DAO `count()` for the read-through.
- `SchemaFreezeTest`: leave `FROZEN` **empty** until release day (then the version-1 assertions
  fail, which is the reminder). If you prefer the map non-empty from day one, pin the baseline and
  accept that every in-place edit before release is a conscious re-pin with a comment.
- `NoDestructiveMigrationTest`: set `SOURCE_DIRS` to the modules that can touch a builder; the floor
  test must name each of them.

Run `./gradlew :data:db:jvmTest` — all green except, possibly, the freeze (see above). Prove one
red: add a column to an entity without bumping the version and watch `OpenFrozenSchemaTest`
(identity mismatch on open) and, once frozen, `SchemaFreezeTest` fail; revert.

## 3. The shell: graph state and safe mode

```bash
cp <skill>/templates/shell/DatabaseOpenError.kt  domain/src/commonMain/kotlin/<pkg>/domain/common/
cp <skill>/templates/shell/AppGraph.kt           di/src/commonMain/kotlin/<pkg>/di/
cp <skill>/templates/shell/SafeModeFiles.kt      platform/src/jvmCommonMain/kotlin/<pkg>/platform/safemode/
```

1. In `Application.onCreate`: `graph = AppGraph(appScope) { openGraph() }; graph.start()`, where
   `openGraph()` prepares ports, calls `DatabaseFactory.open(path, appDatabaseBuilder(context, path))`,
   maps with `toEither()`, and only on `Right` starts Koin.
2. In the activity: collect `graph.state` → splash / normal UI / `SafeModeScreen`.
3. Safe-mode controller: `SaveDataFile` (ZIP → system "Save as"), `Retry` (`graph.retry()` then
   wait for the state to leave `Opening`), optionally `SaveLatestBackup`, `SendReport`.
4. Worker / widget / deep-link entry points: `graph.awaitReady() ?: return`.
5. Two strings: "saved by a newer version — update the app" and "the data file cannot be read".
   Neither mentions reinstalling.

Write `AppGraphTest` (JVM, no Android): the four transitions in
[`references/safe-mode-recovery.md`](references/safe-mode-recovery.md).

## 4. Directories and (Android) OS transfer rules

Fill the table in [`references/local-directories.md`](references/local-directories.md) for your app.
On Android, declare `dataExtractionRules` / `fullBackupContent` accordingly and lock them with an
XML-parsing fitness test (shape in `architecture-fitness-tests`). `db-snapshots/` is excluded
everywhere; secrets are excluded from transfer.

## 5. First release — freeze

On release day: compute `sha256sum schemas/<FQN>/1.json` and read its `identityHash`; write the
pair into `FROZEN` with the date; everyone with a test install reinstalls once; from now on every
entity change is `SCHEMA_VERSION + 1` + `Migration(N, N+1)` in `MIGRATIONS` + chain test green +
(for data moves) a sample-file test. Walk the device section of
[`checklists/local-db-checklist.md`](checklists/local-db-checklist.md) with a build at `N + 1`
over a build at `N` with data.

## 6. Each later schema change

1. Edit entities; bump `SCHEMA_VERSION`; build → `N+1.json` appears; commit it.
2. Add `Migration(N, N+1)` to `MIGRATIONS`; `OpenFrozenSchemaTest` goes green for every version.
3. Append nothing to `FROZEN` yet — the new version is frozen when it ships.
4. Data moved? Add the sample-file test.
5. Device check: snapshot directory appears, byte-identical; app opens; a `before-migration` user
   backup follows.

```bash
./gradlew build
```

Then walk through [`checklists/local-db-checklist.md`](checklists/local-db-checklist.md).
