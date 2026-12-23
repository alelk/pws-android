# pws-android Architecture

The Android host carries **no business logic**. Its sole job is to bootstrap `pws-core` (composite-linked KMP library), provide Android-specific capabilities, and ship signed APKs/AABs per flavor.

```text
┌────────────────────────────────────────────────────────────────────┐
│  pws-android  (this repo)                                          │
│                                                                    │
│  PwsComposeApplication                                             │
│     └─ startKoin { modules(coreModules + androidModules) }         │
│                                                                    │
│  MainActivity                                                      │
│     ├─ enableEdgeToEdge()                                          │
│     ├─ keep-screen-on window flag (AppRoot callback)               │
│     ├─ *ExternalActions impls (share, intents, file pickers)       │
│     └─ setContent { AppRoot(*actions, …) }                         │
│                                                                    │
│  :data:db-android                                                  │
│     ├─ PwsDatabaseProvider (Room + SQLCipher)                      │
│     ├─ KeyManager (Keystore-backed passphrase)                     │
│     ├─ DbKeyConfig (XOR-obfuscated BuildConfig key)                │
│     └─ initDatabase / migrateDataFromPrevDatabase                  │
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
- **External-action implementations** (anything that needs `Context`, `Intent`, Android APIs)
- **Backup/restore** (`BackupManager`, `BackupService`) — wraps `:portable-data` from `pws-core`
- **Flavor-specific code** (donation flows, store-specific bits)

### 2. Persistence layer — `:data:db-android`

Android-specific Room provider with two-layer encryption (see [`data-security.md`](data-security.md)):

| Concern                  | Component                                                   |
|--------------------------|-------------------------------------------------------------|
| Database open + SQLCipher| `PwsDatabaseProvider`                                       |
| Passphrase (per device)  | `KeyManager` → `EncryptedSharedPreferences` (Keystore)      |
| Asset decryption key     | `DbKeyConfig` → XOR-obfuscated `BuildConfig`                |
| First-launch init        | `initDatabase()` — decrypts asset, `sqlcipher_export` → DB  |
| Legacy migration         | `migrateDataFromPrevDatabase()` (3.2.2 → 3.3.0 user data)   |
| Legacy read              | `openReadOnlyDatabase()` (plain SQLite + future SQLCipher)  |
| Schema/DAO               | (lives in `pws-core:data:db-room`)                          |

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

`pws-core` features can't see `Context` / `Intent` / `Uri`. They depend on `*ExternalActions` interfaces; this repo provides the implementations.

**Where to look:**
- Interfaces: `pws-core/features/src/commonMain/kotlin/.../*ExternalActions.kt`
- Implementations: `app-compose/.../MainActivity.kt`
- Wiring: passed into `AppRoot(...)` and forwarded to feature ScreenModels via Koin / CompositionLocal.

**Adding a new external action:**
1. Add the method to the relevant `*ExternalActions` interface in `pws-core`.
2. Consume it in the feature's `ScreenModel`.
3. Implement it here in `MainActivity.kt`.
4. Pass through `AppRoot(...)`.

---

## Preferences flow

```text
DataStore (Preferences, one instance: appSettingsDataStore())
   ▲ DataStoreUserPreferencesRepository   (adapter of the pws-core port UserPreferencesRepository)
   │
Observe/UpdateAppPreferencesUseCase  ──►  ScreenModels and AppRoot (pws-core :features)
```

`MainActivity` does not read DataStore; `AppRoot` observes the theme itself. The only platform effect left in the shell is `onKeepScreenOnChanged`.
Key names live in `ThemePreferences.kt` (G3: never rename). `pws-app-preferences` has a single owner, `LegacyRuStoreEntitlementStore`.

---

## Errors, cancellation, transactions, time

The domain contract is in [`../../pws-core/docs/ARCHITECTURE.md`](../../pws-core/docs/ARCHITECTURE.md) (*Error model*, *Transactions*) and
[`../../pws-core/docs/DATA_FLOW.md`](../../pws-core/docs/DATA_FLOW.md). What this repo adds:

- **One catching helper per module**, `catchingFailure { }` (`:data:content-delivery`, `:app-compose`): `CancellationException` first rethrown, an `Exception` becomes
  `Result.failure`. A cancelled install / import / backup export is not a failure: no `recordError`, no `DownloadState.Error`. Ratchet: `AdapterCatchingRatchetTest`
  (`app-compose`, `KNOWN_*` only shrinks). Known exceptions with a reason: the RuStore SDK boundary and AppMetrica activation still catch `Throwable` (an SDK may throw `Error`) —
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
- [`data-security.md`](data-security.md) — encryption layers (assets + SQLCipher)
- [`release-workflow.md`](release-workflow.md) — signing, CI, GitHub Release flow
- [`../AGENTS.md`](../AGENTS.md) — full operational runbook
- [`../../pws-core/AGENTS.md`](../../pws-core/AGENTS.md) — core library guide

Last reviewed: 2026-12-23 (domain refactoring, stage 16.1)
