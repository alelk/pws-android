# AGENTS.md — pws-android

> Canonical operational runbook for **any** AI coding agent (Claude Code, Cursor, Aider, Copilot,
> Codex, Cody…).
> Auto-loaded by tools that follow the AGENTS.md convention. Claude Code reads `CLAUDE.md` first (a
> thin wrapper) and is pointed here.
> Most business/UI logic lives in **`../pws-core`** — this repo is Android glue.

---

## 1. Repo at a glance

- **Role:** Android host for the PWS songbook. Provides DI bootstrap, DataStore, backup, intents,
  signing, flavors.
- **Primary module:** `:app-compose` (Jetpack Compose + Voyager + Koin).
- **Cross-repo:** `../pws-core` is auto-linked as a Gradle composite build (see
  `settings.gradle.kts`). No `publishToMavenLocal` needed.
- **Toolchain:** JDK 21; versions — in `gradle/libs.versions.toml`; Gradle wrapper (`./gradlew`).

---

## 2. Hot paths (most common commands)

| Goal                              | Command                                           |
|-----------------------------------|---------------------------------------------------|
| Local APK (RU debug, fastest)     | `./gradlew :app-compose:assembleRuDebug`          |
| Compile a flavor of the db module | `./gradlew :data:db-android:compileRuDebugKotlin` |
| Build content-delivery module     | `./gradlew :data:content-delivery:assembleDebug`  |
| Unit tests (db module)            | `./gradlew :data:db-android:testRuDebugUnitTest`  |
| Full app build (all flavors)      | `./gradlew build -x assembleRuRelease -x assembleRustoreRelease -x assembleUkRelease -x assembleFullRelease` |
| E2E smoke (Maestro, ready APK)    | `./e2e/scripts/run-compose.sh --flavor ru --apk <apk>` — takes an emulator by itself, a phone only with `--device` (its app data is never removed); on an emulator a failed install uninstalls the app **with its data** |

**Rule of thumb:** module-scoped tasks first. Only run app-wide `assemble` to verify integration
before declaring work done.

**Gate (step 01+):** `./gradlew build -x assembleRuRelease -x assembleRustoreRelease -x assembleUkRelease -x assembleFullRelease` (release variants need signing; build them separately when signing is configured).
**In the agent sandbox** (linux-arm64): `tools/sandbox-gate.py <stage>` — the same build; failures are compared with
`tools/sandbox-gate-known-failures.txt` (Robolectric cannot run there, so those classes are "not run", not "green").

---

## 3. Flavors

| Flavor    | Books preinstalled in the APK | Package                              | Store       |
|-----------|-------------------------------|--------------------------------------|-------------|
| `ru`      | none *(default)*              | `com.alelk.pws.pwapp`                | Google Play |
| `uk`      | a set, see the build script   | `com.alelk.pws.pwapp.uk`             | Google Play |
| `full`    | none                          | `com.alelk.pws.pwapp.full`           | Google Play |
| `rustore` | `PV3300`                      | `io.github.alelk.pws.app`            | RuStore     |

Preinstalled books: `seedBooksByFlavor` in `app-compose/build.gradle.kts`. The table is checked by `AgentsFactsTest`.

- ❌ **Do not change `applicationIdSuffix`** per flavor — users would see uninstall/reinstall
  confusion.

---

## 4. Architecture (one screen)

```text
MainActivity (Android)
  ├─ initialises Koin via PwsComposeApplication
  ├─ applies the keep-screen-on preference (window flag) when AppRoot reports it
  ├─ waits for DatabaseStartup: only Ready shows what is below, a failure shows "try again" and, when it is final, "start afresh"
  ├─ builds the *ExternalActions of pws-core from platform/ (share, links, file pickers)
  └─ calls AppRoot(...)             ← from pws-core :features
        ↓
     (everything below lives in pws-core)
     Screen → StateScreenModel → UseCase → Repository → Room/Remote
```

This repo only owns Android-specific glue. Anything platform-agnostic belongs in `pws-core`.

- **DI:** Koin, initialised in `PwsComposeApplication`. ScreenModels scoped to Voyager screens (in
  `pws-core`).
- **Preferences:** Jetpack DataStore behind the `UserPreferencesRepository` port (pws-core `:domain`);
  the adapter is `DataStoreUserPreferencesRepository`. Screens and `AppRoot` read/write them through
  use cases (`ObserveAppPreferencesUseCase` / `UpdateAppPreferencesUseCase`); `MainActivity` does not
  touch DataStore.
- **Database:** Room provider lives in `:data:db-android`, schema/DAOs/repos in `pws-core` (
  `:data:db-room`, `:data:repo-room`).
- **Startup:** `DatabaseStartup` (started by `PwsComposeApplication`, repeated by "try again") hands over a safety copy when there is no
  database file, opens the database, prepares `PendingRestore`, runs the legacy migration, applies what it has brought, opens
  `LegacyMigrationGate` — in this order.
  `single<PwsDatabase>` gives only a database that is already open and throws before that. "Start afresh" (`DatabaseStartup.startAfresh`, only
  after the user's confirmation) hands the safety copy over, moves `pws.db*` to `databases/unopened/<time>/`, makes a new passphrase and runs the same startup.
- **DB security:** SQLCipher + Android Keystore — see [
  `docs/data-security.md`](docs/data-security.md).
- **Backup/restore:** `BackupManager` + `BackupService` in `:app-compose`.
- **Errors, cancellation, time (pws-core domain refactoring, 2026-12):** ports and use cases return `Either<DomainError, T>`
  (see [`../pws-core/AGENTS.md`](../pws-core/AGENTS.md) §3); screens show `UiMessage.from(error)`, never `error.message`. Each adapter module here has
  **one** catching helper — `catchingFailure { }` (`:data:content-delivery`, `:data:db-android`, `:app-compose`): `CancellationException` is rethrown first, an
  `Exception` becomes `Result.failure`. A cancelled install or backup import is not a failure (no telemetry error, no `DownloadState.Error`).
  `Clock` is provided by Koin (`ContentDeliveryModule` passes it to `ImportBookBundleUseCase`); do not call `Clock.System` in new code.
- **Auto Backup:** scheduled by an `AfterCommitListener` of pws-core `RoomTransactionRunner` after **any** committed write transaction —
  there is no `onDataChanged()` call to add in repositories or here.

Deep dive: [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md), [`docs/MODULES.md`](docs/MODULES.md).

---

## 5. Module map (canonical: `settings.gradle.kts`)

| Module                   | Purpose                                                                                           |
|--------------------------|---------------------------------------------------------------------------------------------------|
| `:app-compose`           | **Primary** — Compose host activity, DI bootstrap, DataStore, backup                              |
| `:data:db-android`       | Android Room provider, SQLCipher integration, content decrypt key, legacy DB migration            |
| `:data:content-delivery` | Book catalog fetch (Ktor), download + verify + import of `.book.yaml.gz.enc` bundles, Koin wiring |

Composite-built dependencies from `../pws-core`:
`:domain` · `:domain:domain-test-fixtures` · `:portable-data` · `:data:db-room` (+test fixtures) ·
`:data:repo-room` · `:features` · `:core:navigation`.

---

## 6. Source layout shortcuts

```
app-compose/src/main/kotlin/io/github/alelk/pws/android/compose/
  ├ MainActivity.kt              activity + AppRoot wiring, behind DatabaseState.Ready
  ├ PwsComposeApplication.kt     telemetry, Koin start, starts DatabaseStartup
  ├ DatabaseStartup.kt           the startup order, whether the database is ready, failed launches in a row (JVM-testable)
  ├ DatabaseUnavailableScreen.kt shown while the database is being opened and when it has not opened
  ├ di/                          Koin modules; loading order in AppModules.kt
  ├ platform/                    Android side of the *ExternalActions (share, links, backup file, bundle import)
  ├ ThemePreferences.kt          app-settings DataStore + key names (G3)
  ├ DataStoreUserPreferencesRepository.kt  UserPreferencesRepository adapter
  ├ BackupManager.kt             export (database + what waits for its songs) / restore of user data (pws-core use cases)
  ├ PwsBackupAgent.kt            Android Backup: writes the YAML copy (nothing unless the database is ready and the copy is whole), on restore only stores it
  ├ SafetyCopy.kt                 filesDir/user_data_safety_copy.yaml: the data next to the database, written after leaving the app
  ├ PendingRestore.kt            copy from the old phone, manual import, records of an old database: applied book by book (files: see its KDoc)
  ├ PendingRestoreFiles.kt       those files and the moves between them; the one place that deletes a pending file
  ├ BackupRestoreEvents.kt       the `backup_restore` event: counts only
  ├ LegacyMigrationGate.kt       barrier: nothing installs books or restores data before the legacy migration
  ├ CatchingFailure.kt           the module's one catching helper
  ├ telemetry/                   AppMetrica adapter; exception messages are stripped (WithoutMessages.kt)
  └ donation/                    donation prompt state

data/db-android/src/main/kotlin/io/github/alelk/pws/database/
  ├ PwsDatabaseProvider.kt       Room.databaseBuilder() + SQLCipher factory + withPwsSchema(); runs the legacy migration
  ├ DatabaseOpener.kt            opens the database once and remembers it; a failure is an answer with a reason (no Android, JVM-testable)
  ├ DatabaseOpening.kt           that answer: Ready or Failed(DatabaseFailure, cause)
  ├ DatabaseFiles.kt             the database file and its directory; sets a database aside in unopened/ and settles a move that was cut off
  ├ SelfHealingOpenHelperFactory.kt  discards a half-created database and opens again, once
  ├ discardHalfCreatedDatabase.kt    deletes only a file whose schema creation never finished
  ├ migrateDataFromPrevDatabase.kt   legacy database files: attempts, quarantine (never deleted)
  ├ LegacyQuarantine.kt          encrypted ones that were given up unread come back from quarantine
  ├ LegacyUserData.kt            the user's records of a legacy database → Backup → the pending restore of the shell
  ├ LegacyBooksInstallation.kt   the books of a legacy database: into an empty current one, in one transaction
  ├ CatchingFailure.kt           the module's one catching helper
  ├ openReadOnlyDatabase.kt      read-only access to legacy DB files (plain SQLite, then SQLCipher)
  ├ MigrationDbSource.kt         one read interface over both SQLite drivers
  ├ DbKeyConfig.kt               XOR-obfuscated BuildConfig content key reconstruction
  ├ PwsContentKey.kt             public wrapper around DbKeyConfig.keyHex()
  ├ security/DatabaseKeys.kt     which DB passphrase is used and when a new one is made (no Android, JVM-testable)
  ├ security/KeyManager.kt       its Android side: AES-GCM Keystore key, encrypted passphrase in SharedPreferences
  └ support/                     legacy DB schema readers (1x/2x providers)

data/content-delivery/src/main/kotlin/io/github/alelk/pws/contentdelivery/
  ├ ContentKeyProvider.kt        fun interface — decouples encryption key from db-android
  ├ CatchingFailure.kt           the module's one catching helper (cancellation rethrown first)
  ├ catalog/                     BookCatalogRepositoryImpl (Ktor → books-catalog.json → BookCatalogEntry), MultiSourceBookCatalogRepository,
  │                              PreferredCatalogSourceStore (+ SharedPrefs impl)
  ├ install/
  │   ├ BookImporterImpl.kt      BookBundle → pws-core ImportBookBundleUseCase (one transaction)
  │   ├ InstallBookUseCaseImpl.kt  download (Ktor+progress) → verify SHA-256 → decrypt → import
  │   ├ UninstallBookUseCaseImpl.kt   deletion; blocks ASSET source
  │   ├ UpdateInstalledBookUseCaseImpl.kt  re-download + import (implements pws-core `UpdateInstalledBookUseCase`)
  │   ├ ImportBundleFromFileUseCase.kt, SeedBooksFromAssetsUseCase.kt
  └ di/ContentDeliveryModule.kt  Koin module — accepts catalogUrl + ContentKeyProvider

e2e/                             Maestro E2E flows + reports
```

---

## 7. Canonical patterns

### External actions (Android interop)

Features in `pws-core` are platform-agnostic. Android-specific actions (share, links, file picker, …) are passed in as
`*ExternalActions` data classes of callbacks **declared in `pws-core`**; the Android implementations live in `platform/`,
and `MainActivity.kt` puts them together.

```kotlin
// in MainActivity.kt
val shareActions = AndroidShareActions(this, get(), toaster)

AppRoot(
    songDetailExternalActions = remember { SongDetailExternalActions(shareText = shareActions::shareText) },
    settingsExternalActions = settingsActions,
    onKeepScreenOnChanged = ::setKeepScreenOn,
    …
)
```

If a feature needs a new Android-only capability, add the callback to the relevant `ExternalActions` class in `pws-core`,
implement it in `platform/`, wire it in `MainActivity.kt`.

### Preferences (DataStore behind a port)

Display settings are not passed through `AppRoot`. The port lives in `pws-core` `:domain`
(`UserPreferencesRepository`); `featuresModule` binds an in-memory default and `PwsComposeApplication`
overrides it with `DataStoreUserPreferencesRepository` (module loaded after `featuresModule`). Screen
models call the use cases; `AppRoot` observes the theme itself. The only platform effect left in the
shell is `onKeepScreenOnChanged`: it gets `true` with the "keep screen on" preference, and for ten minutes after a song is opened or
turned to (`KeepScreenOnForSong` in `pws-core:features`). Key names live in `ThemePreferences.kt` (G3: never rename).

### Maestro testability

```kotlin
Modifier.semantics { testTagsAsResourceId = true }
```

Apply on the shell root composable so Maestro can address Compose nodes by `testTag`.

### Edge-to-edge

`enableEdgeToEdge()` is already wired in `MainActivity`. Don't remove.

---

## 8. Hard rules

### Architecture

- ❌ **No Android-specific calls inside `pws-core`** — expose an `ExternalActions` callback in
  `pws-core` and implement it here.
- ✅ **Domain + UI lives in `pws-core` first**; this repo only adds Android glue.
- ✅ **Use Composite build** — never edit Maven-cached `pws-core` JARs to fix Android issues; edit
  the `pws-core` source.
- ❌ **No Room DAO use outside `:data:db-android`** (shell and `:data:content-delivery` go through
  repositories) — pinned by `DirectDaoAccessTest` (ratchet `KNOWN_DIRECT_DAO_USERS`, only shrinks).
- ✅ **Flavors share one contract**: every `src/{ru,uk,full,rustore}/.../flavor/FlavorIntegration.kt`
  declares the same public names — `FlavorContractTest`.
- ❌ **RuStore SDK (`ru.rustore.*`) only under `src/rustore` / `src/testRustore`** —
  `PaymentSdkIsolationTest`.
- ❌ **No hardcoded `Toast.makeText(…, "text")` in the shell** — `ShellStringsTest` (ratchet).
- ❌ **No bare `runCatching` / `catch (e: Exception)` around suspend code outside the module's `catchingFailure`** — a swallowed
  `CancellationException` turns leaving a screen into a "failed install". Pinned by `AdapterCatchingRatchetTest` (`KNOWN_*` only shrinks); behaviour:
  `CancellationNotAFailureTest`, `CatalogCancellationTest`; installs: `CancellationInsideInstallTest` (Robolectric). The ratchet scans `:app-compose`
  and `:data:content-delivery`; for `:data:db-android` the rule is enforced on review.
- ✅ **Use cases here follow pws-core shape**: `UpdateInstalledBookUseCaseImpl`, `InstallBookUseCaseImpl`, `UninstallBookUseCaseImpl` implement the
  `fun interface`s of `:domain/booklibrary/usecase` (the only use cases with a platform implementation, `UseCaseShapeTest` in pws-core).
- ✅ **Nested transactions behave like on the JVM driver** (the inner block joins the outer one; the outer `Left` rolls back) also with SQLCipher —
  `NestedTransactionCompatModeTest` (`:data:db-android`, Robolectric: **runs in CI and on the owner's Mac**, not in the agent sandbox).
- ⚠️ **Robolectric tests are not run in the agent sandbox** (linux-arm64): `:data:db-android`, `:app-compose`, `:data:content-delivery` unit tests that need
  native SQLite or `Context` are compiled here and run on the Mac — say "not run" in reports, do not claim them green.

### The user's data (plan `2026-12-23_user-data-safety`)

- ❌ **Never delete or overwrite the only copy** (database, pending restore, safety copy, old database, stored passphrase, its key): rename or copy
  until a checked replacement is next to it. Every line of `:app-compose` and `:data:db-android` that deletes, renames or overwrites is listed with
  its reason — `OnlyCopyIsNeverDeletedTest`. In `:data:content-delivery` and pws-core it is enforced on review.
- ❌ **One door to the database and to its passphrase** (`DatabaseStartup` → `PwsDatabaseProvider.open` → `DatabaseOpener`, `DatabaseKeys`) —
  `OneDoorToDatabaseTest`.
- ❌ **A new passphrase only when there is no `pws.db`** — `DatabaseKeysTest`. A failure to open is an answer with a reason, never a crash
  loop or an automatic new database — `DatabaseOpenerTest`, `DatabaseStartupTest`.
- ❌ **Exception messages never leave the phone** (they quote song texts): report through `Telemetry.recordError` with a literal label; crashes
  go through the crash transformer — `TelemetryCarriesNoMessageTest`, `WithoutMessagesTest`. Data is never put into an event or an attribute
  (enforced on review; `TelemetryPrivacy` of pws-core drops unknown keys).
- ✅ **Data that comes by itself is applied once per song and keeps what the phone has** — `PendingRestoreTest`, `PendingRestoreSafetyTest`,
  `BackupWiringTest`; a song that the installed edition does not have waits — `PendingRestoreOlderEditionTest`; records of an old database go
  the same way — `LegacyRecordsHandOverTest`, `LegacyRecordsAtFirstLaunchTest`.
- ❌ **A record leaves the pending file only when its commit is on the disk** — `PendingRestoreDurabilityTest`.
- ❌ **An incomplete copy takes the place of no other**, in the cloud or next to the database — `ExportWithPendingTest`, `DatabaseStartupTest`,
  `SafetyCopyTest`; a copy that cannot be read gives way only to a newer one from the cloud — `UnreadableCopyTest`.

### Secrets / signing

- ❌ **Never commit** `local.properties`, `keystore.properties`, `*.keystore`, `*.jks`.
- ❌ **Do not change `applicationIdSuffix`** per flavor.
- ❌ **Don't disable SQLCipher integration** in `:data:db-android` — see [
  `docs/data-security.md`](docs/data-security.md).
- ❌ **Don't embed the prod DB decryption key** in source. It comes from the `DB_DECRYPT_KEY_PROD`
  GitHub Actions secret. Debug builds use the public debug key.

### RuStore (`rustore` flavor) — compatibility with the published fork

- ✅ **Storage names are pinned (G3)**: DataStore `app-settings`, `pws-app-preferences`, SharedPreferences
  `pws_donation` / `pws_catalog_source` / `pws_database_open`, DB `pws.db` — `StorageNamesPinnedTest`.
- ❌ **A new file or store** gets its row in "Files of the app" of `docs/data-security.md` first: whether another phone gets it is
  decided there, and both backup rule XML files are that table. `BackupRulesTest`.
- ❌ **Never rename, clear, delete or open a second DataStore on `pws-app-preferences`** (keys
  `purchase_full_access`, `purchase_subscription_until`). It is the paid status of existing RuStore
  users; `LegacyRuStoreEntitlementStore` is its only owner and writes are monotonic (grant/extend only).
- ✅ **Anything that installs books or restores user data at startup awaits `LegacyMigrationGate`**
  (legacy DB migration runs first). Keep `DATABASE_PREV_NAMES` complete — a missing legacy file name
  silently loses users' favorites/history.
- ❌ **Only `DatabaseStartup` opens the database** (`PwsDatabaseProvider.open`): opening creates the file, and after that nobody can tell
  that the data had been lost. A background entry point waits for `DatabaseStartup.outcome()` (as `PwsBackupAgent` does), and in
  `MainActivity` whatever needs a repository is made inside `Songbook()`. `OneDoorToDatabaseTest`, `DatabaseStartupTest`.
- ❌ **Nothing in `databases/unopened/` is read or deleted by the app**, and `PwsDatabaseProvider.setAside` is called by `DatabaseStartup` alone: before it
  the safety copy must have been handed over. `DatabaseOpenerTest`, `OnlyCopyIsNeverDeletedTest`.
- ✅ Purchases are a build flag: `-Ppws.rustore.purchasesEnabled=true` (default off →
  `MonetizationMode.PremiumComingSoon`, the Pay SDK is not even in Koin).
- See `docs/ai/plans/2026-09-29_rustore-release-compat-pro-coming-soon_plan.md` (§3 invariants).

### Build / R8

- ❌ **Никогда не добавляй `-keep class <пакет>.** { *; }`** в
  `app-compose/proguard-rules.pro`. Такое правило отключает и shrinking, и обфускацию для целого
  дерева пакетов — именно так DEX однажды дорос до 36.8 МБ, а Google Play поставил
  «App optimization: Low». Любое keep-правило — точечное и с комментарием «зачем».
  Закреплено тестом `ProguardRulesTest` (единственное осознанное исключение — `net.zetetic.database.**`).
  См. `docs/ai/plans/2026-09-10_app-optimization-r8_plan.md`.

### Static analysis (Detekt + ktlint)

- `./gradlew build` runs Detekt and ktlint over main **and** test sources; findings recorded before
  step 01.3 live in per-module `detekt-baseline.xml` / `ktlint-baseline.xml`. The gate blocks only
  *new* findings.
- ❌ **Baselines only shrink.** Never regenerate one to absorb new findings and never add
  `@Suppress` without a one-line reason — fix the code (or the shared `detekt.yml` / `.editorconfig`
  if the rule is wrong for the whole repo).
- Fix a module's debt, then re-record: `./gradlew :<module>:ktlintGenerateBaseline :<module>:detektBaseline`
  (review the diff: it must only lose entries). Auto-format with `./gradlew :<module>:ktlintFormat`.

### Compose specifics for this host

- ✅ **`enableEdgeToEdge()`** stays in `MainActivity`.
- ✅ **`Modifier.semantics { testTagsAsResourceId = true }`** on the shell root for Maestro.
- ✅ **Display settings** go through `UserPreferencesRepository` (one DataStore instance from
  `appSettingsDataStore()`); `MainActivity` does not read DataStore and `AppRoot` takes no settings.

---

## 9. Workflows (checklists)

### Add a feature

1. **Domain** models + use cases → `pws-core:domain`.
2. **UI state** + `ScreenModel` → `pws-core:features` (see `pws-core/AGENTS.md` § 7 for ScreenModel
   rules).
3. If an **Android-only API** is needed (share, intent, file picker, biometric…) → add the callback
   to the relevant `ExternalActions` class in `pws-core`.
4. **Implement** that callback in `platform/` and wire it in `MainActivity.kt`.
5. **Test** with `./gradlew :app-compose:assembleRuDebug` and an E2E flow.

### Change DB schema

1. Update Room entities/DAOs in `pws-core` (`:data:db-room`), bump `PwsDatabase.version`.
2. Write migration `MIGRATION_N_N+1` (KMP form, `migrate(SQLiteConnection)`) in pws-core
   `:data:db-room` `PwsSchema.kt` and add it to `PWS_MIGRATIONS` — every builder (`PwsDatabaseProvider`, tests) gets it
   through `withPwsSchema()`. Never build a `PwsDatabase` without `withPwsSchema()`: it also creates `songs_fts`,
   which Room does not manage (`SongSearchSchema`).
3. Update repository implementations in `pws-core` (`:data:repo-room`).
4. If adding a TypeConverter (enum, value class, etc.) — add to `DbTypeConverters.kt` in
   `:data:db-room`.
5. Run `:data:db-android:testRuDebugUnitTest`.

### Add a flavor-specific UI override

- Use `app-compose/src/<flavor>/` source set.
- Prefer adding to `pws-core` with a flag if the override is just data, not platform code.

---

## 10. Documentation index (read on demand)

| When you need…                                          | Open                                                   |
|---------------------------------------------------------|--------------------------------------------------------|
| Doc directory overview                                  | [`docs/README.md`](docs/README.md)                     |
| Android-side architecture (host, DI, DataStore, backup) | [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)         |
| Module inventory                                        | [`docs/MODULES.md`](docs/MODULES.md)                   |
| DB encryption, bundle crypto, Keystore                  | [`docs/data-security.md`](docs/data-security.md)       |
| Release / signing / CI workflow                         | [`docs/release-workflow.md`](docs/release-workflow.md) |
| **In-flight plans (read first when relevant!)**         | [`docs/ai/plans/`](docs/ai/plans/)                     |
| Cross-repo context (modules, conventions)               | [`../pws-core/AGENTS.md`](../pws-core/AGENTS.md)       |
| Claude-specific niceties (skills, etc.)                 | [`CLAUDE.md`](CLAUDE.md)                               |

---

## 11. Cross-repo navigation

Most domain/UI lives in `pws-core`. If `grep` here returns nothing, search `../pws-core/`. The
composite build means changes in either repo affect this build automatically — **only on a machine with both
checkouts**. CI and `release-build.yml` take pws-core from GitHub Packages at the `pws` version of
`gradle/libs.versions.toml`: release pws-core first, then raise that version, then push here.

---

## 12. Don't waste tokens on

These paths are noise — never grep, list, or read them unless the user explicitly references them:

- `build/`, `*/build/`, `.gradle/`, `.kotlin/`, `output/`
- `*.iml`, `.idea/`
- `gradle-wrapper.jar`
- `app-compose/src/main/res/raw/` binary assets unless explicitly relevant
- `data/db-android/src/test/resources/test-db/` test DB fixtures unless touching migrations

---

*Maintenance note: when conventions, flavors, or hard rules change, update this file. If a section
grows past one screen, split it into `docs/` and link from here.*
