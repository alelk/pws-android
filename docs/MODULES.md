# pws-android Modules

Current modules from `settings.gradle.kts` and their responsibilities.

## Local modules

| Module                   | Purpose                                                                        |
|--------------------------|--------------------------------------------------------------------------------|
| `:app-compose`           | **Primary host.** Compose Activity, DI bootstrap, DataStore, backup, donations |
| `:data:db-android`       | Android Room provider, SQLCipher integration, content key, legacy migration    |
| `:data:content-delivery` | Book catalog (Ktor HTTP), encrypted bundle download + import, Koin DI wiring   |

## Composite-build dependencies (from `../pws-core`)

| Maven coordinate                                  | Mapped project                        |
|---------------------------------------------------|---------------------------------------|
| `io.github.alelk.pws.domain:domain`               | `:domain`                             |
| `io.github.alelk.pws.domain:domain-test-fixtures` | `:domain:domain-test-fixtures`        |
| `io.github.alelk.pws.portable:portable-data`      | `:portable-data`                      |
| `io.github.alelk.pws.data:db-room`                | `:data:db-room`                       |
| `io.github.alelk.pws.data:db-room-test-fixtures`  | `:data:db-room:db-room-test-fixtures` |
| `io.github.alelk.pws.data:repo-room`              | `:data:repo-room`                     |
| `io.github.alelk.pws.features:features`           | `:features`                           |
| `io.github.alelk.pws.core:core-navigation`        | `:core:navigation`                    |

Substitution happens automatically when `../pws-core` exists. Otherwise the Maven coordinates
resolve via GitHub Packages.

## Dependency direction

```text
:app-compose ──► :data:db-android
            │     └► pws-core :data:db-room, :domain, :portable-data
            │
            ├► :data:content-delivery
            │     ├► pws-core :domain (repository and use-case interfaces; writes go through BookContentWriter)
            │     ├► pws-core :portable-data (ImportBookBundleUseCase, BundleSerializer, BundleCrypto)
            │     └── Ktor CIO
            │
            ├► pws-core :data:repo-room ─► pws-core :data:db-room ─► pws-core :domain
            ├► pws-core :features ─► pws-core :domain, :core:navigation
            └► pws-core :portable-data ─► pws-core :domain
```

Direction rule: `:app-compose` and data modules depend on `pws-core` modules. **Never the other way
around.** `pws-core` must not import Android types.

## Key code locations

### `:app-compose`

```
app-compose/src/main/kotlin/io/github/alelk/pws/android/compose/
  MainActivity.kt                  activity + AppRoot wiring (does not read DataStore)
  PwsComposeApplication.kt         telemetry, Koin start
  DatabaseStartup.kt               startup order, state of the database, failed launches in a row, "start afresh"
  DatabaseUnavailableScreen.kt     shown until the database is ready; "try again" and "start afresh"
  di/                              Koin modules
  platform/                        Android side of the pws-core *ExternalActions
  ThemePreferences.kt              DataStore keys / serialisers
  BackupManager.kt                 export / restore of user data
  PwsBackupAgent.kt                Android Backup agent
  PendingRestore.kt                applies the copy from the old phone, a manual import and the records of an older database book by book
  PendingRestoreFiles.kt           its files and the moves between them
  di/CommitDurability.kt           forces the commits of the database to the disk before `PendingRestore` gives a record up
  BackupRestoreEvents.kt           the `backup_restore` event: counts only
  LegacyMigrationGate.kt           nothing installs books or restores data before the legacy migration
  SafetyCopy.kt                    copy of the user's data next to the database, for when its file is lost
  telemetry/                       AppMetrica adapter, consent
  CatchingFailure.kt               the module's one catching helper (cancellation rethrown first)
  donation/                        donation prompt state
app-compose/src/<flavor>/          flavor-specific overrides (ru / uk / full / rustore)
```

### `:data:db-android`

```
data/db-android/src/main/kotlin/io/github/alelk/pws/database/
  PwsDatabaseProvider.kt           Room.databaseBuilder() + SupportOpenHelperFactory(passphrase)
  DatabaseOpener.kt                opens the database once and remembers it; a failure is an answer (no Android)
  DatabaseOpening.kt               that answer: Ready or Failed with a reason
  DatabaseFiles.kt                 the database file and its directory; sets a database aside in unopened/
  SelfHealingOpenHelperFactory.kt  discards a half-created database and opens again, once
  discardHalfCreatedDatabase.kt    deletes only a file whose schema creation never finished
  migrateDataFromPrevDatabase.kt   legacy database files: attempts, quarantine
  LegacyUserData.kt                the user's records of a legacy database as a Backup, handed over to the pending restore
  LegacyBooksInstallation.kt       the books of a legacy database, in one transaction
  LegacyQuarantine.kt              encrypted databases that were given up unread come back from quarantine
  CatchingFailure.kt               the module's one catching helper
  openReadOnlyDatabase.kt          read-only access to legacy DB files
  MigrationDbSource.kt             one read interface over both SQLite drivers
  DbKeyConfig.kt                   XOR-obfuscated BuildConfig content key reconstruction
  PwsContentKey.kt                 public wrapper around it
  security/DatabaseKeys.kt         which DB passphrase is used and when a new one is made (no Android)
  security/KeyManager.kt           its Android side (Keystore AES-GCM key + SharedPreferences)
  support/                         legacy DB schema helpers (1x/2x providers)
```

Startup order, the stores on the phone and the screen shown when the database does not open:
[`ARCHITECTURE.md`](ARCHITECTURE.md#startup).

### `:data:content-delivery`

```
data/content-delivery/src/main/kotlin/io/github/alelk/pws/contentdelivery/
  ContentKeyProvider.kt              fun interface — decouples key from :data:db-android
  CatchingFailure.kt                 the module's one catching helper (cancellation rethrown first)
  catalog/                           BookCatalogRepositoryImpl (Ktor GET → books-catalog.json → BookCatalogEntry),
                                     MultiSourceBookCatalogRepository, PreferredCatalogSourceStore (+ SharedPrefs impl)
  install/
    BookImporterImpl.kt              BookBundle → pws-core ImportBookBundleUseCase (one transaction)
    InstallBookUseCaseImpl.kt        download (Ktor+onDownload progress) → SHA-256 → decrypt → import
    UninstallBookUseCaseImpl.kt      deletion; guards ASSET source
    UpdateInstalledBookUseCaseImpl.kt  re-download + import (pws-core UpdateInstalledBookUseCase)
    ImportBundleFromFileUseCase.kt, SeedBooksFromAssetsUseCase.kt
  di/ContentDeliveryModule.kt        Koin module factory(catalogUrl, keyProvider)
```

HttpClient singleton (CIO engine) created in `ContentDeliveryModule`, shared by catalog +
downloader. `InstallBookUseCase`, `UninstallBookUseCase` and `UpdateInstalledBookUseCase` are the `fun interface`s of pws-core
`:domain/booklibrary/usecase` (the only use cases with a platform implementation, `UseCaseShapeTest`).

### E2E

```
e2e/
  flows/        Maestro flow YAMLs (compose/ — the app; smoke/ — the first, text-based suite)
  scripts/      run-compose.sh (flows/compose), run-local.sh (flows/smoke)
  config/       app ids, selectors, timeouts
  reports/      generated reports (ignore)
```

## Module-task quick reference

| Task                              | Command                                           |
|-----------------------------------|---------------------------------------------------|
| Compile `:app-compose` (RU debug) | `./gradlew :app-compose:assembleRuDebug`          |
| Compile `:data:db-android`        | `./gradlew :data:db-android:compileRuDebugKotlin` |
| Build `:data:content-delivery`    | `./gradlew :data:content-delivery:assembleDebug`  |
| Test `:data:db-android`           | `./gradlew :data:db-android:testRuDebugUnitTest`  |
| Full app build (all flavors)      | `./gradlew build -x assembleRuRelease -x assembleRustoreRelease -x assembleUkRelease -x assembleFullRelease` |
| E2E smoke (Maestro, RU flavor)    | `./e2e/scripts/run-compose.sh --flavor ru`        |

Last reviewed: 2026-12-24 (user data safety, stage 23.1)
