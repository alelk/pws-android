# pws-android Architecture

The Android host carries **no business logic**. Its sole job is to bootstrap `pws-core` (composite-linked KMP library), provide Android-specific capabilities, and ship signed APKs/AABs per flavor.

```text
┌────────────────────────────────────────────────────────────────────┐
│  pws-android  (this repo)                                          │
│                                                                    │
│  PwsComposeApplication                                             │
│     ├─ startKoin { modules(appModules(…)) }                        │
│     └─ DatabaseStartup.start() (in the background)                 │
│                                                                    │
│  MainActivity                                                      │
│     ├─ enableEdgeToEdge()                                          │
│     ├─ keep-screen-on window flag (AppRoot callback)               │
│     ├─ *ExternalActions from platform/ (share, links, files)       │
│     └─ setContent { AppRoot(*actions, …) once DatabaseState.Ready }│
│                                                                    │
│  :data:db-android                                                  │
│     ├─ PwsDatabaseProvider (Room + SQLCipher)                      │
│     ├─ KeyManager (Keystore-backed passphrase)                     │
│     ├─ DbKeyConfig (XOR-obfuscated BuildConfig key)                │
│     └─ migrateDataFromPrevDatabase (legacy files)                  │
└────────────────────────────────────────────────────────────────────┘
         │
         │ (composite Gradle build)
         ▼
┌────────────────────────────────────────────────────────────────────┐
│  pws-core  (../pws-core)                                           │
│  Screen → StateScreenModel → UseCase → Repository → Room/Remote    │
│  (everything platform-agnostic lives here)                         │
└────────────────────────────────────────────────────────────────────┘
```

---

## Layers in this repo

### 1. Host layer — `:app-compose`

Single owner of:
- **Activity lifecycle** (`MainActivity`)
- **DI bootstrap** (`PwsComposeApplication` → Koin)
- **Preferences** via Jetpack DataStore (`ThemePreferences`)
- **External-action implementations** (`platform/`: anything that needs `Context`, `Intent`, Android APIs)
- **Backup/restore**: `BackupManager` (pws-core export / restore use cases), `PwsBackupAgent` (Android Backup), `PendingRestore` (applies
  the copy from the old phone, a manual import and the records of an older database book by book; every exported copy is the database
  plus what still waits there), `SafetyCopy`
  (the same YAML kept next to the database, written after the user leaves the app); the YAML format is `BackupService` of `:portable-data`
- **Flavor-specific code** (donation flows, store-specific bits)

### 2. Persistence layer — `:data:db-android`

Android-specific Room provider. The database is encrypted with SQLCipher; downloaded and preinstalled books are encrypted
bundles (see [`data-security.md`](data-security.md)).

| Concern                   | Component                                                                        |
|---------------------------|----------------------------------------------------------------------------------|
| Database open + SQLCipher | `PwsDatabaseProvider` (file `pws.db`), `DatabaseOpener`                          |
| Passphrase (per device)   | `KeyManager` → Keystore AES-GCM key, ciphertext in `SharedPreferences`           |
| Bundle decryption key     | `DbKeyConfig` → XOR-obfuscated `BuildConfig`                                     |
| File that does not open   | `SelfHealingOpenHelperFactory` + `discardHalfCreatedDatabase`                    |
| Legacy migration          | `migrateDataFromPrevDatabase()`, `getUserData()` → `Backup`                      |
| Legacy quarantine         | `recheckQuarantinedDatabases()`: encrypted files that were given up unread       |
| Set aside ("start afresh")| `DatabaseFiles` → `databases/unopened/`                                          |
| Legacy read               | `openReadOnlyDatabase()` (plain SQLite, then SQLCipher)                          |
| Schema/DAO                | (lives in `pws-core:data:db-room`)                                               |

---

## What lies on the phone

| What | Where | Who writes |
|---|---|---|
| the user's data and the books | `databases/pws.db`, encrypted | `:data:db-android`, pws-core repositories |
| its passphrase | `shared_prefs/pws_db_security_v2.xml`, encrypted with a Keystore key | `KeyManager` |
| the safety copy | `filesDir/user_data_safety_copy.yaml`, not encrypted by the app | `SafetyCopy` |
| records that wait for their songs | `filesDir/pending_user_restore*.yaml`, not encrypted by the app | `PendingRestore` |
| old and set aside databases | `databases/legacy-migrated/`, `databases/unopened/` | never deleted |

The full table, with what a backup and a device transfer take, is in [`data-security.md`](data-security.md). `PendingRestore` applies
each record once, when its book is installed and has the song number, and keeps what the phone has (`RestorePolicy.KeepExisting`); a manual
import overwrites for the songs that are here and leaves the rest waiting. A record leaves the pending file only after its commit has been
forced to the disk (`makeCommitsDurable`).

---

## Startup

`DatabaseStartup` runs in the application scope, so a recreated activity does not cut it short. "Try again" is the same function.

1. No database file, but a safety copy → the copy goes to `PendingRestore`. Before the opening, which creates the file. If it cannot be
   handed over, the database is not opened.
2. `PwsDatabaseProvider.open` and one query.
3. `PendingRestore.prepare()`, the flavor's tasks, the migration of older databases: their books go into an empty database, the user's
   records to `PendingRestore`. If there was an old database, `PendingRestore.apply()` at once: the first screen has its records.
4. `LegacyMigrationGate` opens — even if 3 has failed — and the state becomes `Ready`.

| State                 | `MainActivity` shows                    | `PwsBackupAgent.onBackup`                       |
|-----------------------|-----------------------------------------|-------------------------------------------------|
| `Opening`             | an empty screen in the user's theme     | waits up to 20 s, then writes nothing           |
| `Ready`               | the app                                 | writes the copy, if it has a record of the user and nothing that waits was left out |
| `Failed(reason, n)`   | why, "Try again", sometimes "Start afresh" | nothing: the copy in the cloud stays         |
| `Broken(error)`       | throws it: no native library            | nothing                                         |

Reasons (`DatabaseFailure`): `NoSpace` — the disk is full, also when the passphrase could not be saved; `KeyLost`; `Unreadable` — not a
database for this passphrase, damaged, or a schema refused by Room; `KeyUnavailable` — anything else, a later attempt may succeed.
`n` is the number of failed launches in a row (`SharedPreferences` `pws_database_open`), `Ready` resets it. Only launches whose failure was on
the screen are counted: the process may have been started for a cloud backup alone.

**"Start afresh"** (`DatabaseStartup.startAfresh`, under the same lock as the startup) is offered at once for `KeyLost` and `Unreadable`, from
the third launch for `KeyUnavailable`, never for `NoSpace`, and not while the safety copy cannot be read. After a confirmation: the safety copy →
`PendingRestore`; `PwsDatabaseProvider.setAside` (the database goes to `databases/unopened/<time>/`, a new passphrase is made); the startup
from step 1. The confirmation holds for the failure it was given on: a second tap does nothing. What survives a cut:
[`data-security.md`](data-security.md).

---

## Cross-repo composite build

`settings.gradle.kts` detects `../pws-core` on disk and links it as `includeBuild` with explicit `dependencySubstitution`. Modules wired in:

```text
io.github.alelk.pws.domain:domain                    → :domain
io.github.alelk.pws.domain:domain-test-fixtures      → :domain:domain-test-fixtures
io.github.alelk.pws.portable:portable-data           → :portable-data
io.github.alelk.pws.data:db-room                     → :data:db-room
io.github.alelk.pws.data:db-room-test-fixtures       → :data:db-room:db-room-test-fixtures
io.github.alelk.pws.data:repo-room                   → :data:repo-room
io.github.alelk.pws.features:features                → :features
io.github.alelk.pws.core:core-navigation             → :core:navigation
```

If `../pws-core` is absent, the build falls back to GitHub Packages Maven resolution.

---

## External actions pattern

`pws-core` features can't see `Context` / `Intent` / `Uri`. They declare `*ExternalActions` data classes of callbacks; this repo
provides the callbacks.

**Where to look:**
- Declarations: `pws-core/features/src/commonMain/kotlin/.../*ExternalActions.kt`
- Implementations: `app-compose/.../platform/`
- Wiring: `MainActivity.kt` passes them into `AppRoot(...)`, which provides them as CompositionLocals.

**Adding a new external action:**
1. Add the callback to the relevant `*ExternalActions` class in `pws-core`.
2. Use it in the feature.
3. Implement it here in `platform/`.
4. Pass it to `AppRoot(...)` in `MainActivity.kt`.

---

## Preferences flow

```text
DataStore (Preferences, one instance: appSettingsDataStore())
   ▲ DataStoreUserPreferencesRepository   (adapter of the pws-core port UserPreferencesRepository)
   │
Observe/UpdateAppPreferencesUseCase  ──►  ScreenModels and AppRoot (pws-core :features)
```

`MainActivity` does not read DataStore; `AppRoot` observes the theme itself. The only platform effect left in the shell is `onKeepScreenOnChanged`: `true` with the "keep screen on" preference, and for ten minutes after a song is opened or turned to.
Key names live in `ThemePreferences.kt` (G3: never rename). `pws-app-preferences` has a single owner, `LegacyRuStoreEntitlementStore`.

---

## Errors, cancellation, transactions, time

The domain contract is in [`../../pws-core/docs/ARCHITECTURE.md`](../../pws-core/docs/ARCHITECTURE.md) (*Error model*, *Transactions*) and
[`../../pws-core/docs/DATA_FLOW.md`](../../pws-core/docs/DATA_FLOW.md). What this repo adds:

- **One catching helper per module**, `catchingFailure { }` (`:data:content-delivery`, `:data:db-android`, `:app-compose`): `CancellationException` first rethrown, an `Exception` becomes
  `Result.failure`. A cancelled install / import / backup export is not a failure: no `recordError`, no `DownloadState.Error`. Ratchet: `AdapterCatchingRatchetTest`
  (`app-compose`, `KNOWN_*` only shrinks; it scans `:app-compose` and `:data:content-delivery` — for `:data:db-android` the rule is enforced on review). Known exceptions with a reason: the RuStore SDK boundary and AppMetrica activation still catch `Throwable` (an SDK may throw `Error`) —
  open question for the owner (note O-11.2-6, step 11.2).
- **Port results** in this repo are `Either<DomainError, T>` where the port is a pws-core repository (`BookCatalogRepositoryImpl` → `Infrastructure("fetch catalog", cause)`;
  uninstall of a built-in book → `Validation(NotAllowed, "book")`, `NotFound(InstalledBook, id)`). Install progress stays a `Flow<DownloadState>`; `DownloadState.Error.message` is still an
  English technical text shown as is (known; noted in step 14.2d of the domain refactoring plan).
- **Transactions**: the Room provider (`PwsDatabaseProvider`) opens the database; transactions and after-commit listeners belong to pws-core `RoomTransactionRunner`. With SQLCipher
  (`SupportOpenHelperFactory`, "compatibility mode") a nested block still joins the outer transaction — `NestedTransactionCompatModeTest` (Robolectric, owner's Mac).
- **Time**: `Clock` comes from Koin (`ContentDeliveryModule` gives it to `ImportBookBundleUseCase`); `RuStoreCompatEntitlementRepository` still defaults to `Clock.System` (legacy, outside the pws-core ratchet).

---

## Flavors

See `AGENTS.md` § 3 for the table. Flavor source sets in `app-compose/src/<flavor>/` override `main/` resources where needed. `applicationIdSuffix` is fixed per the package column — **do not change it**.

---

## Related docs

- [`MODULES.md`](MODULES.md) — module inventory and dependency graph
- [`data-security.md`](data-security.md) — encryption layers (bundles + SQLCipher)
- [`release-workflow.md`](release-workflow.md) — signing, CI, GitHub Release flow
- [`../AGENTS.md`](../AGENTS.md) — full operational runbook
- [`../../pws-core/AGENTS.md`](../../pws-core/AGENTS.md) — core library guide

Last reviewed: 2026-12-24 (user data safety, stage 23.1)
