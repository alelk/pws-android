# Local APK E2E

Black-box smoke tests for a ready local APK using Maestro.

## Scope

Phase 1 covers only local execution for `ru` APK:

- app installs successfully
- app launches and shows home content
- basic search returns non-empty result set

> **A phone keeps its data with `run-compose.sh` only.** Without `--device` it picks an emulator (`emulator-NNNN`), never a phone. On a
> phone named by `--device <serial>` it never uninstalls the app and never clears its data: a failed install ends the run, and `--clean` and
> flows that clear the state (`clearState`, `17-backup-restore`) are refused. On an emulator a failed `install -r` still uninstalls the app
> together with its data. `run-local.sh` (its smoke flow starts with `clearState`), `rustore-entitlement.sh` and a hand-run `maestro test`
> have **no such guard**: run them on an emulator.

`run-local.sh` is the old smoke run: without `--apk` it takes the 2.3.1 APK named in `e2e/config/local-apk.env`. For the current app
use `run-compose.sh` with `--apk` (below).

## Files

- `e2e/config/local-apk.env` - local APK path, app id, and smoke strings
- `e2e/flows/smoke/install-and-songs.yaml` - launch + songs availability smoke
- `e2e/flows/smoke/search-basic.yaml` - basic search smoke
- `e2e/flows/smoke/suite.yaml` - suite entrypoint
- `e2e/scripts/run-local.sh` - local runner script

## Prerequisites

- Android emulator/device available via `adb`
- Maestro CLI installed and available as `maestro`

## Run

```bash
cd /Users/alexelkin/Projects/software-development/pws-android
chmod +x ./e2e/scripts/run-local.sh
./e2e/scripts/run-local.sh --flavor ru
```

## Override APK path

```bash
cd /Users/alexelkin/Projects/software-development/pws-android
./e2e/scripts/run-local.sh --flavor ru --apk /absolute/path/to/app.apk
```

## Outputs

- JUnit reports: `e2e/reports/`
- Debug artifacts/screenshots: `e2e/artifacts/`

## Troubleshooting

- `No adb device/emulator is ready` - start emulator and wait until it is fully booted.
- `Required command is missing: maestro` - install Maestro CLI and ensure it is in `PATH`.
- Search smoke fails with empty results - adjust `SEARCH_QUERY` in `e2e/config/local-apk.env` to a
  guaranteed dataset query.

---

## Compose app E2E (app-compose, locale-independent)

Full E2E suite for `app-compose` APK. Tests are **locale-independent**: selectors use
stable `contentDescription` values added to `pws-core/features`, not localized text.

### How locale-independence works

| Element                  | Selector                                                           | Where set                                                                                     |
|--------------------------|--------------------------------------------------------------------|-----------------------------------------------------------------------------------------------|
| Nav tabs                 | `contentDescription = destination.route` (`"home"`, `"search"`, …) | `NavigationBar.kt`                                                                            |
| Favorite FAB             | `contentDescription = "action:toggle-favorite"`                    | `SongDetailScreen.kt`                                                                         |
| More actions menu        | `contentDescription = "action:more-actions"`                       | `SongDetailScreen.kt`                                                                         |
| Edit song action         | `.testTag("action:edit-song")`                                     | `SongDetailSheets.kt`                                                                         |
| Edit tags action         | `.testTag("action:edit-tags")`                                     | `SongDetailSheets.kt`                                                                         |
| Save button              | `contentDescription = "action:save"`                               | `SongEditScreen.kt`                                                                           |
| Add tag FAB              | `contentDescription = "action:add-tag"`                            | `TagsScreen.kt`                                                                               |
| Search field             | `contentDescription = "field:search"`                              | `SearchField.kt`                                                                              |
| Song list rows           | `contentDescription = "Song number N"`                             | `SongListItem.kt` (pre-existing)                                                              |
| **Settings icon**        | `.testTag("action:open-settings")`                                 | `SettingsAction.kt`, `HomeScreen.kt`, `HistoryScreen.kt`, `FavoritesScreen.kt`, `LibraryScreen.kt`, `SearchScreen.kt`, `TagsScreen.kt` |
| **Number search button** | `.testTag("action:number-search")`                                 | `HomeSearch.kt` (`HomeSearchField`)                                                           |
| **Home search field**    | `.testTag("field:home-search")`                                    | `HomeSearch.kt` (`HomeSearchField`)                                                           |
| **Home suggestion N**    | `.testTag("home-suggestion-N")`                                    | `HomeScreen.kt`                                                                               |
| **Search suggestion N**  | `.testTag("song-suggestion-N")`                                    | `SearchScreen.kt`                                                                             |
| **Search cancel**        | `.testTag("action:search-cancel")`                                 | `SearchScreen.kt`                                                                             |
| **Number input field**   | `.testTag("field:number-input")`                                   | `NumberInputModal.kt`                                                                         |
| **Number suggestion N**  | `.testTag("number-suggestion-N")`                                  | `NumberInputModal.kt`                                                                         |
| **Clear history button** | `.testTag("action:clear-history")`                                 | `HistoryScreen.kt`                                                                            |
| **Confirm clear dialog** | `.testTag("action:confirm-clear-history")`                         | `HistoryScreen.kt` (`ClearHistoryDialog`)                                                     |
| Tag list rows            | `.testTag("tag-row-{name}")`                                       | `TagsScreen.kt` (`TagListItem`)                                                               |

Search query `"1"` is used because it is numeric and guaranteed to return results in every flavour.

### Flow catalogue

| File                              | Type         | What it tests                                                          |
|-----------------------------------|--------------|------------------------------------------------------------------------|
| `01-app-launch.yaml`              | smoke        | launch, all nav tabs visible                                           |
| `02-search-basic.yaml`            | smoke        | search "1" → results → open song                                       |
| `03-song-detail-actions.yaml`     | smoke        | open song, verify actions sheet                                        |
| `04-favorites-add-verify.yaml`    | mutation     | add favorite → verify in Favorites tab                                 |
| `05-history-after-open.yaml`      | diagnostic   | history recorded after opening song (run separately while stabilizing) |
| `06-tags-create-assign.yaml`      | mutation     | create tag → assign to song                                            |
| `07-song-edit-title.yaml`         | mutation     | edit song title → verify                                               |
| `08-navigation-tabs.yaml`         | smoke        | all 4 nav tabs open without error                                      |
| `09-books-to-song.yaml`           | smoke        | Books → book song list → open song                                     |
| `10-settings-open.yaml`           | smoke        | settings icon → open → back                                            |
| `11-home-number-search.yaml`      | smoke        | home number-search modal → suggestion → song                           |
| `12-favorites-remove.yaml`        | mutation     | add favorite → remove → verify gone                                    |
| `13-tag-to-songs.yaml`            | mutation     | create tag → assign → tap tag → tag-songs screen                       |
| `14-history-clear-all.yaml`       | mutation     | populate history → clear all → verify empty                            |
| `15-search-empty-results.yaml`    | smoke        | query with no matches → empty state                                    |
| `16-home-recently-viewed.yaml`    | smoke        | open song → home "recently viewed" → tap card                          |
| `18-home-search-suggestions.yaml` | smoke        | home inline search → suggestion → song                                 |
| `20-search-misspelled.yaml`       | smoke        | a word with one misprint finds a song (index dictionary on SQLCipher)  |
| `suite.yaml`                      | smoke bundle | flows 01 02 03 08 09 (read-only)                                       |
| `suite-full.yaml`                 | full bundle  | all smoke + mutation flows                                             |

### Shared subflows (`_helpers/`)

Common sequences are factored out as Maestro `runFlow` subflows so that 11 main
flows no longer duplicate the same 7-step search/open-song boilerplate.

| Helper                        | What it does                                                                 |
|-------------------------------|------------------------------------------------------------------------------|
| `cold-start.yaml`             | `launchApp clearState:true` + wait Home (use as first step of mutation flow) |
| `open-song-1-via-search.yaml` | Search tab → numeric query → tap song-row-1 → wait detail                    |
| `populate-history.yaml`       | open song + dwell past 5s HistoryRecorder threshold + back to root           |
| `create-tag.yaml`             | Tags tab → add → type TEST_TAG_NAME → save → scroll to it                    |
| `assign-tag-to-song-1.yaml`   | open song → more → edit-tags → pick TEST_TAG_NAME → save                     |

Edit a selector or timeout once in `_helpers/` instead of 11 times across flows.

### Prerequisites

- Android emulator/device available via `adb`
- Maestro CLI installed: `curl -Ls https://get.maestro.mobile.dev | bash`
- APK at `output/compose/pws-app-release-<version>-<flavor>.apk` (version from `app.version`,
  flavor defaults to `ru`)
- **pws-core rebuilt** after Phase 2 testTag changes and APK reinstalled

### Run (smoke suite)

```bash
cd /Users/alexelkin/Projects/software-development/pws-android
./e2e/scripts/run-compose.sh
```

### Device and remote adb server

```bash
./e2e/scripts/run-compose.sh --device emulator-5556   # a particular device
```

`ANDROID_ADB_SERVER_ADDRESS`, if set (an adb server on another machine), is passed to Maestro as `--host`: Maestro does not read it itself.

### Run against another flavor

`--flavor` selects the build variant to test (`ru` default, or `uk` / `full` / `rustore`).
The APK path and `applicationId` are resolved automatically for the chosen flavor
(matching `app-compose/build.gradle.kts` `productFlavors`); override either with `--apk` /
`--app-id` if needed.

```bash
./e2e/scripts/run-compose.sh --flavor uk
./e2e/scripts/run-compose.sh --flavor rustore --full --clean
```

### RuStore: "Pro — coming soon" flows (`flows/compose/rustore/`)

Plan 2026-09-29, T-E03. Build: `rustore` with purchases disabled (default). Flows 02/03 need a
debuggable build (`rustoreDebug`) because the Pro state is injected with `run-as`.

| Flow                                         | Precondition                                  | What it checks                                                                                  |
|----------------------------------------------|-----------------------------------------------|-------------------------------------------------------------------------------------------------|
| `rustore/01-free-user-sees-coming-soon.yaml` | clean state (no entitlement)                  | favorites / edit / tags / share / theme each show `sheet:pro-coming-soon`; nothing is performed |
| `rustore/02-pro-user-actions-work.yaml`      | `e2e/scripts/rustore-entitlement.sh lifetime` | actions work, no sheet                                                                          |
| `rustore/03-settings-pro-status.yaml`        | any; pass `EXPECTED_PRO_STATUS`               | status line in Settings, "Learn more" opens the sheet                                           |

```bash
./e2e/scripts/run-compose.sh --flavor rustore --clean --flow flows/compose/rustore/01-free-user-sees-coming-soon.yaml
e2e/scripts/rustore-entitlement.sh lifetime
./e2e/scripts/run-compose.sh --flavor rustore --flow flows/compose/rustore/02-pro-user-actions-work.yaml
# 03 with the expected (localized) status line, directly via maestro:
maestro test e2e/flows/compose/rustore/03-settings-pro-status.yaml --env-file e2e/config/compose.env \
  --env APP_ID=io.github.alelk.pws.app --env EXPECTED_PRO_STATUS="Pro активна навсегда"
```

`rustore-entitlement.sh <kind>` writes the fork's `pws-app-preferences` file (kinds: `none`,
`lifetime`, `sub_future`, `sub_past`, `sub_and_full`, `bad_date`, `corrupted`; dates relative to
today) and `rustore-entitlement.sh show` prints its SHA-256. Full upgrade procedure:
[`tools/rustore-upgrade-test.md`](../tools/rustore-upgrade-test.md).

### Run full suite (includes mutation tests)

```bash
./e2e/scripts/run-compose.sh --full
```

### Run one or several flows by number

The simplest way — pass the flow number(s) as positional arguments:

```bash
./e2e/scripts/run-compose.sh 2              # → 02-search-basic.yaml
./e2e/scripts/run-compose.sh 4 5 6 --clean  # → 04, 05, 06 with pm clear
./e2e/scripts/run-compose.sh 14 --retries 2 # → 14, retry once on flake
./e2e/scripts/run-compose.sh 02-search-basic # → also works by basename
```

(Legacy form `--flow flows/compose/02-search-basic.yaml` still works.)

### Override APK / app id

```bash
./e2e/scripts/run-compose.sh --apk /path/to/other.apk
./e2e/scripts/run-compose.sh --flavor uk --app-id custom.app.id
```

### Clean state + retries (recommended for CI)

```bash
./e2e/scripts/run-compose.sh --full --clean --retries 2
```

- `--clean` runs `adb shell pm clear $APP_ID` before the first flow so the
  whole run starts from a fresh app state (required for reproducible full-suite).
- `--retries N` retries each failed flow up to N times.

### Outputs

- **JUnit reports** (one per flow): `e2e/reports/<timestamp>-compose-<flavor>/junit-<flow>.xml`
- **Maestro debug output** (screenshots, hierarchy dumps):
  `e2e/artifacts/<timestamp>-compose-<flavor>/<flow>/`; the pictures of `takeScreenshot` are in its `takeScreenshot/` (Maestro 2.12 takes only
  a relative path, so the runner passes `SCREENSHOTS_DIR=.`)

`run-compose.sh` sets a UTF-8 locale when there is none: without it Maestro types Cyrillic as unreadable signs. A hand-run `maestro test` needs
`LC_ALL=C.UTF-8` (macOS: `en_US.UTF-8`).

### Troubleshooting

- `No adb device ready` — start the Android emulator and wait for boot to complete.
- `Unable to launch app` — restart adb: `adb kill-server && adb start-server`.
- Nav tap fails — rebuild `pws-core` after the `contentDescription` changes and reinstall the APK.
- `Element not found: Id matching regex: home|library` — the soft keyboard is covering the
  bottom nav bar. Maestro drops occluded nodes from the hierarchy, so the nav tabs go
  *missing* rather than just untappable, and no timeout helps. Insert
  `- runFlow: _helpers/dismiss-keyboard.yaml` before the nav tap.
  Note this only reproduces with a full-size keyboard: on an emulator with
  `hw.keyboard=yes` Gboard often shows a floating toolbar instead, the nav bar stays
  visible, and the same flow passes — which is why the failure looks flaky.
- **Never use `hideKeyboard`.** In Maestro 2.5.1 it sends the app to the launcher. Every
  later command then fails with the same misleading "not found" error, and a flow whose
  remaining assertions are all `assertNotVisible` goes *green against the launcher*.
  Use `_helpers/dismiss-keyboard.yaml` (a `notVisible`-guarded Back press) instead.
