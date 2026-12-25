#!/usr/bin/env bash
# Run Maestro E2E tests for app-compose against a local APK.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
E2E_DIR="$ROOT_DIR/e2e"
CONFIG_FILE="$E2E_DIR/config/compose.env"
ARTIFACTS_DIR="$E2E_DIR/artifacts"
REPORTS_DIR="$E2E_DIR/reports"

usage() {
  cat <<'EOF'
Run Maestro compose E2E flows against a local APK.

Usage:
  ./e2e/scripts/run-compose.sh [options] [FLOW...]

Device: without --device only an emulator (emulator-NNNN) is used, never a phone.
On a phone (--device) the runner never uninstalls the app and never clears its data:
--clean and flows that clear the state (clearState, 17-backup-restore) are refused,
and a failed install ends the run.

Positional FLOW arguments select specific flows by number or filename:
  2                # → flows/compose/02-search-basic.yaml
  4 5 6            # → flows 04, 05, 06 (in order)
  02-search-basic  # → flows/compose/02-search-basic.yaml (basename without .yaml)

When no positional args are given, runs the smoke suite (or full suite with --full).

Options:
  --device SERIAL  adb device to run on; the only way to run on a phone
  --flavor NAME    Build flavor to test: ru, uk, full, rustore (default: ru)
  --apk PATH       Override APK path from compose.env / flavor default
  --app-id ID      Override application id from compose.env / flavor default
  --flow PATH      [legacy] run a single flow (path relative to e2e/)
  --full           Run full suite including mutating tests
  --clean          adb pm clear $APP_ID before the first flow (recommended for CI / full suite)
  --retries N      Retry each failed flow up to N times (default: 0; set to 1+ in CI)
  --dry-run        Print resolved config and exit
  -h, --help       Show this help

Examples:
  ./e2e/scripts/run-compose.sh                       # smoke suite, ru flavor, install -r, no pm clear
  ./e2e/scripts/run-compose.sh --flavor uk           # smoke suite against the uk flavor APK
  ./e2e/scripts/run-compose.sh --flavor rustore --full --clean  # full suite, RuStore flavor, clean state (CI)
  ./e2e/scripts/run-compose.sh 2                     # single flow by number
  ./e2e/scripts/run-compose.sh 4 5 6 --clean         # several flows by number, with pm clear
  ./e2e/scripts/run-compose.sh 14 --retries 2        # one flow, retry on flake
EOF
}

# Default applicationId per flavor (must match app-compose/build.gradle.kts productFlavors).
default_app_id() {
  case "$1" in
    ru)      echo "com.alelk.pws.pwapp" ;;
    full)    echo "com.alelk.pws.pwapp.full" ;;
    uk)      echo "com.alelk.pws.pwapp.uk" ;;
    rustore) echo "io.github.alelk.pws.app" ;;
    *)       echo "[ERROR] Unknown flavor: $1 (expected: ru, uk, full, rustore)" >&2; return 1 ;;
  esac
}

require_cmd() {
  command -v "$1" >/dev/null 2>&1 && return
  echo "[ERROR] Required command not found: $1" >&2
  exit 1
}

now_ts() { date +"%Y%m%d-%H%M%S"; }

APK_OVERRIDE=""
APP_ID_OVERRIDE=""
FLOW_OVERRIDE=""
FLAVOR="ru"
DEVICE_OVERRIDE=""
USE_FULL="false"
DRY_RUN="false"
CLEAN_STATE="false"
RETRIES="0"
SELECTED_FLOWS=()

while [[ $# -gt 0 ]]; do
  case "$1" in
    --device)
      [[ -n "${2:-}" ]] || { echo "[ERROR] --device needs a serial" >&2; exit 1; }
      DEVICE_OVERRIDE="$2"; shift 2 ;;
    --flavor)  FLAVOR="${2:-}"; shift 2 ;;
    --apk)     APK_OVERRIDE="${2:-}"; shift 2 ;;
    --app-id)  APP_ID_OVERRIDE="${2:-}"; shift 2 ;;
    --flow)    FLOW_OVERRIDE="${2:-}"; shift 2 ;;
    --full)    USE_FULL="true"; shift ;;
    --clean)   CLEAN_STATE="true"; shift ;;
    --retries) RETRIES="${2:-1}"; shift 2 ;;
    --dry-run) DRY_RUN="true"; shift ;;
    -h|--help) usage; exit 0 ;;
    --*) echo "[ERROR] Unknown option: $1" >&2; usage; exit 1 ;;
    *)         SELECTED_FLOWS+=("$1"); shift ;;
  esac
done

DEFAULT_APP_ID="$(default_app_id "$FLAVOR")" || exit 1

# Resolve a positional selector (number or basename) to a flow path.
# Number: "2" → "02-*.yaml" (zero-padded prefix, glob match).
# Name:   "02-search-basic" → "02-search-basic.yaml".
resolve_flow() {
  local sel="$1"
  local flows_dir="$E2E_DIR/flows/compose"

  if [[ "$sel" =~ ^[0-9]+$ ]]; then
    local padded; padded="$(printf '%02d' "$sel")"
    local matches=("$flows_dir"/"$padded"-*.yaml)
    if [[ ! -f "${matches[0]}" ]]; then
      echo "[ERROR] No flow matches number $sel (looking for $padded-*.yaml)" >&2
      return 1
    fi
    if (( ${#matches[@]} > 1 )); then
      echo "[ERROR] Ambiguous selector $sel — multiple matches:" >&2
      printf '  - %s\n' "${matches[@]}" >&2
      return 1
    fi
    echo "${matches[0]}"
    return 0
  fi

  local path="$flows_dir/${sel%.yaml}.yaml"
  if [[ ! -f "$path" ]]; then
    echo "[ERROR] No such flow: $path" >&2
    return 1
  fi
  echo "$path"
}

[[ -f "$CONFIG_FILE" ]] || { echo "[ERROR] Missing config: $CONFIG_FILE" >&2; exit 1; }
# shellcheck source=/dev/null
source "$CONFIG_FILE"

APP_VERSION="$(cat "$ROOT_DIR/app.version" 2>/dev/null || true)"
APK_PATH="${APK_OVERRIDE:-${APK_PATH:-$ROOT_DIR/output/compose/pws-app-release-${APP_VERSION}-${FLAVOR}.apk}}"
APP_ID="${APP_ID_OVERRIDE:-${APP_ID:-$DEFAULT_APP_ID}}"

[[ -z "$APK_PATH" ]] && { echo "[ERROR] APK_PATH not set" >&2; exit 1; }
[[ -z "$APP_ID" ]]   && { echo "[ERROR] APP_ID not set" >&2; exit 1; }

if [[ "$DRY_RUN" == "true" ]]; then
  echo "[DRY-RUN] FLAVOR=$FLAVOR"
  echo "[DRY-RUN] APK_PATH=$APK_PATH"
  echo "[DRY-RUN] APP_ID=$APP_ID"
  echo "[DRY-RUN] USE_FULL=$USE_FULL"
  echo "[DRY-RUN] CLEAN_STATE=$CLEAN_STATE"
  echo "[DRY-RUN] RETRIES=$RETRIES"
  if (( ${#SELECTED_FLOWS[@]} > 0 )); then
    echo "[DRY-RUN] SELECTED:"
    for sel in "${SELECTED_FLOWS[@]}"; do
      if path="$(resolve_flow "$sel" 2>&1)"; then
        echo "  - $sel → $path"
      else
        echo "  - $sel → ERROR: $path"
      fi
    done
  elif [[ -n "$FLOW_OVERRIDE" ]]; then
    echo "[DRY-RUN] FLOW=$FLOW_OVERRIDE"
  elif [[ "$USE_FULL" == "true" ]]; then
    echo "[DRY-RUN] FLOW=<full suite>"
  else
    echo "[DRY-RUN] FLOW=<smoke suite>"
  fi
  exit 0
fi

[[ -f "$APK_PATH" ]] || { echo "[ERROR] APK not found: $APK_PATH" >&2; exit 1; }

require_cmd adb
require_cmd maestro

# Maestro types the text of a flow through its JVM, which reads the arguments in the encoding of the locale: without UTF-8 a Cyrillic word is typed
# as unreadable signs, and a search flow is red for no reason of the app.
if [[ "$(locale charmap 2>/dev/null)" != "UTF-8" ]]; then
  UTF8_LOCALE="$(locale -a 2>/dev/null | grep -iE '^(C|en_US)\.utf-?8$' | head -n 1 || true)"
  [[ -n "$UTF8_LOCALE" ]] || { echo "[ERROR] No UTF-8 locale (C or en_US): set LC_ALL to one of 'locale -a'" >&2; exit 1; }
  export LC_ALL="$UTF8_LOCALE"
fi

is_emulator() { [[ "$1" =~ ^emulator-[0-9]+$ ]]; }

# The device: --device, else ANDROID_SERIAL if it names an emulator, else the first emulator.
# A phone is never picked by itself: the suite can destroy the app's data.
ONLINE_DEVICES="$(adb devices | awk 'NR>1 && $2=="device" {print $1}')"
DEVICE_ID="$DEVICE_OVERRIDE"
if [[ -z "$DEVICE_ID" ]] && is_emulator "${ANDROID_SERIAL:-}"; then
  DEVICE_ID="$ANDROID_SERIAL"
fi
if [[ -z "$DEVICE_ID" ]]; then
  for serial in $ONLINE_DEVICES; do
    if is_emulator "$serial"; then DEVICE_ID="$serial"; break; fi
  done
fi
if [[ -z "$DEVICE_ID" ]]; then
  echo "[ERROR] No online emulator. Start one first; a phone is used only with --device <serial>." >&2
  exit 1
fi
grep -qxF -- "$DEVICE_ID" <<<"$ONLINE_DEVICES" \
  || { echo "[ERROR] Device is not online: $DEVICE_ID" >&2; exit 1; }
# Every adb call below (and in scripts started from here) goes to this device.
export ANDROID_SERIAL="$DEVICE_ID"
echo "[INFO] Device: $DEVICE_ID"

# Maestro does not read ANDROID_ADB_SERVER_ADDRESS itself (a remote adb server).
MAESTRO=(maestro)
if [[ -n "${ANDROID_ADB_SERVER_ADDRESS:-}" ]]; then
  MAESTRO+=(--host "$ANDROID_ADB_SERVER_ADDRESS")
fi
MAESTRO+=(--device "$DEVICE_ID")

# Maestro 2.12 takes only a relative path in takeScreenshot and puts the picture into the debug output of the flow; an older one resolves it against
# the current directory. So Maestro runs in e2e/screenshots; every other path given to it is absolute.
run_maestro() { (cd "$SCREENSHOTS_DIR" && "${MAESTRO[@]}" "$@"); }

# Safety net: flows such as 19-onboarding-offline-skip toggle airplane mode. If one
# fails mid-way the device could be left offline, breaking every subsequent flow (and
# the next run). Restore connectivity on exit. Not on a phone: the flows that toggle it
# are refused there, and its airplane mode is its owner's choice.
restore_network() {
  adb shell cmd connectivity airplane-mode disable >/dev/null 2>&1 \
    || adb shell "settings put global airplane_mode_on 0; am broadcast -a android.intent.action.AIRPLANE_MODE --ez state false" >/dev/null 2>&1 \
    || true
}
if is_emulator "$DEVICE_ID"; then
  trap restore_network EXIT
fi

SCREENSHOTS_DIR="$E2E_DIR/screenshots"
mkdir -p "$ARTIFACTS_DIR" "$REPORTS_DIR" "$SCREENSHOTS_DIR"
RUN_ID="$(now_ts)-compose-$FLAVOR"
RUN_DIR="$ARTIFACTS_DIR/$RUN_ID"
REPORT_DIR="$REPORTS_DIR/$RUN_ID"
mkdir -p "$RUN_DIR" "$REPORT_DIR"

# ---------------------------------------------------------------------------
# Env vars forwarded to every flow — built from compose.env keys.
# Only keys matching ^[A-Z_][A-Z0-9_]*= are forwarded; everything else (blank
# lines, comments, malformed entries) is ignored.
# ---------------------------------------------------------------------------
MAESTRO_ENV=()
while IFS= read -r line; do
  [[ "$line" =~ ^[[:space:]]*# ]] && continue
  [[ "$line" =~ ^[[:space:]]*$ ]] && continue
  [[ "$line" =~ ^([A-Z_][A-Z0-9_]*)= ]] || continue
  key="${BASH_REMATCH[1]}"
  val="${!key:-}"
  MAESTRO_ENV+=(--env "$key=$val")
done < "$CONFIG_FILE"
# APP_ID is resolved by the script itself (flavor default / --app-id / compose.env
# override) and is normally commented out in compose.env, so it would otherwise be
# skipped by the loop above. Forward it explicitly — flows reference it as
# "appId: ${APP_ID}" and fail with "Unable to launch app undefined" without it.
MAESTRO_ENV+=(--env "APP_ID=$APP_ID")
MAESTRO_ENV+=(--env "SCREENSHOTS_DIR=.")

# ---------------------------------------------------------------------------
# Flow lists
# ---------------------------------------------------------------------------
SMOKE_FLOWS=(
  01-app-launch.yaml
  02-search-basic.yaml
  03-song-detail-actions.yaml
  08-navigation-tabs.yaml
  09-books-to-song.yaml
  10-settings-open.yaml
  11-home-number-search.yaml
  15-search-empty-results.yaml
  16-home-recently-viewed.yaml
  18-home-search-suggestions.yaml
  20-search-misspelled.yaml
)
FULL_FLOWS=(
  "${SMOKE_FLOWS[@]}"
  # Mutation flows — all use clearState:true for isolation.
  04-favorites-add-verify.yaml
  05-history-after-open.yaml
  06-tags-create-assign.yaml
  07-song-edit-title.yaml
  12-favorites-remove.yaml
  13-tag-to-songs.yaml
  14-history-clear-all.yaml
  17-backup-restore.yaml
  # Toggles airplane mode — keep last so a connectivity hiccup can't cascade to others.
  19-onboarding-offline-skip.yaml
)

FLOWS_TO_RUN=()
if (( ${#SELECTED_FLOWS[@]} > 0 )); then
  for sel in "${SELECTED_FLOWS[@]}"; do
    resolved="$(resolve_flow "$sel")" || exit 1
    FLOWS_TO_RUN+=("$resolved")
  done
elif [[ -n "$FLOW_OVERRIDE" ]]; then
  FLOWS_TO_RUN=("$E2E_DIR/$FLOW_OVERRIDE")
elif [[ "$USE_FULL" == "true" ]]; then
  FLOWS_TO_RUN=("${FULL_FLOWS[@]/#/$E2E_DIR/flows/compose/}")
else
  FLOWS_TO_RUN=("${SMOKE_FLOWS[@]/#/$E2E_DIR/flows/compose/}")
fi

# ---------------------------------------------------------------------------
# A phone keeps its owner's data: refuse whatever would clear it, before anything is touched.
# ---------------------------------------------------------------------------
# True if the flow, or a subflow it runs, clears the app state. An unreadable subflow counts too.
clears_state() {
  local flow="$1" sub
  [[ "$(basename "$flow")" == "17-backup-restore.yaml" ]] && return 0 # pm clear between its phases
  [[ -f "$flow" ]] || return 0
  [[ -n "$(grep -v '^[[:space:]]*#' "$flow" | grep 'clearState' | grep -v 'clearState:[[:space:]]*false')" ]] && return 0
  while IFS= read -r sub; do
    clears_state "$(dirname "$flow")/$sub" && return 0
  done < <(sed -nE 's/^[[:space:]]*(-[[:space:]]+)?(runFlow|file):[[:space:]]*"?([^"#{[:space:]]+)"?.*/\3/p' "$flow")
  return 1
}

if ! is_emulator "$DEVICE_ID"; then
  if [[ "$CLEAN_STATE" == "true" ]]; then
    echo "[ERROR] --clean clears the app data: emulator only, not $DEVICE_ID" >&2
    exit 1
  fi
  for flow in "${FLOWS_TO_RUN[@]}"; do
    if clears_state "$flow"; then
      echo "[ERROR] $(basename "$flow") clears the app data: emulator only, not $DEVICE_ID" >&2
      exit 1
    fi
  done
fi

echo "[INFO] Installing APK: $APK_PATH"
adb install -r "$APK_PATH" || {
  if ! is_emulator "$DEVICE_ID"; then
    echo "[ERROR] Install failed on $DEVICE_ID. The app and its data are left as they are." >&2
    exit 1
  fi
  echo "[WARN] Install failed, uninstalling first..."
  adb uninstall "$APP_ID" >/dev/null 2>&1 || true
  adb install "$APK_PATH"
}

if [[ "$CLEAN_STATE" == "true" ]]; then
  echo "[INFO] Clearing app data: $APP_ID"
  adb shell pm clear "$APP_ID" >/dev/null
fi

# ---------------------------------------------------------------------------
# Run a single flow with up to $RETRIES retries.
# Emits one JUnit XML per flow into $REPORT_DIR.
# Retry safety: mutation flows all start with cold-start.yaml (clearState: true),
# so a retry always begins from a clean app state. Smoke flows use clearState: false
# and may see leftover state from a prior attempt — keep RETRIES=0 locally.
# ---------------------------------------------------------------------------

# Special handler for the backup/restore test (17-backup-restore).
# Maestro runScript cannot call Java/adb (GraalJS sandbox blocks interop),
# so host-side file transfer is done here between the two Maestro phases.
_run_backup_restore() {
  local debug="$1"
  local junit="$2"
  local export_flow="$E2E_DIR/flows/compose/17-backup-restore.yaml"
  local verify_flow="$E2E_DIR/flows/compose/_helpers/backup-restore-verify.yaml"

  # Clean up stale backup files so only one file exists after export
  adb shell "rm -f /sdcard/Download/pws_backup_*.pws" 2>/dev/null || true

  # Phase 1: populate data + export (backup saved to Downloads via file picker)
  echo "[INFO]   Phase 1/2: setup and export"
  run_maestro test "$export_flow" \
    --debug-output "$debug" \
    "${MAESTRO_ENV[@]}" || { echo "[FAIL]   export phase failed"; return 1; }

  # Clear app private data; the backup file in Downloads is untouched
  echo "[INFO]   Clearing app state"
  adb shell pm clear "$APP_ID" > /dev/null

  # Phase 2: relaunch → import via UI → verify
  echo "[INFO]   Phase 2/2: import via UI and verify restore"
  run_maestro test "$verify_flow" \
    --debug-output "$debug" \
    --format junit \
    --output "$junit" \
    "${MAESTRO_ENV[@]}"
}

run_flow() {
  local idx="$1"
  local total="$2"
  local flow="$3"
  local name; name="$(basename "$flow" .yaml)"
  local debug="$RUN_DIR/$name"
  local junit="$REPORT_DIR/junit-$name.xml"
  mkdir -p "$debug"

  local attempt=1
  local max_attempts=$((RETRIES + 1))
  while (( attempt <= max_attempts )); do
    if (( attempt == 1 )); then
      echo "[INFO] [$idx/$total] Running: $name"
    else
      echo "[INFO] [$idx/$total] Retry $((attempt - 1))/$RETRIES: $name"
    fi

    local ok=false
    if [[ "$name" == "17-backup-restore" ]]; then
      _run_backup_restore "$debug" "$junit" && ok=true
    else
      run_maestro test "$flow" \
          --debug-output "$debug" \
          --format junit \
          --output "$junit" \
          "${MAESTRO_ENV[@]}" && ok=true
    fi

    if $ok; then
      echo "[PASS] [$idx/$total] $name"
      return 0
    fi
    attempt=$((attempt + 1))
  done

  echo "[FAIL] [$idx/$total] $name (after $RETRIES retries)"
  return 1
}

# ---------------------------------------------------------------------------
# Main loop
# ---------------------------------------------------------------------------
TOTAL=${#FLOWS_TO_RUN[@]}
FAILED=()
PASSED=0
for i in "${!FLOWS_TO_RUN[@]}"; do
  flow="${FLOWS_TO_RUN[$i]}"
  idx=$((i + 1))
  if run_flow "$idx" "$TOTAL" "$flow"; then
    PASSED=$((PASSED + 1))
  else
    FAILED+=("$(basename "$flow")")
  fi
done

echo ""
echo "[INFO] JUnit reports: $REPORT_DIR"
echo "[INFO] Artifacts:     $RUN_DIR"

if [[ ${#FAILED[@]} -eq 0 ]]; then
  echo "[OK] All $TOTAL flow(s) passed"
else
  echo "[FAIL] $PASSED/$TOTAL passed, ${#FAILED[@]} failed:"
  printf '  - %s\n' "${FAILED[@]}"
  exit 1
fi
