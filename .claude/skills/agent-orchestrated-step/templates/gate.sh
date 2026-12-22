#!/usr/bin/env bash
# Run a gate command with its output in a log file, never in an agent's context.
# Prints: exit status and duration, the failure lines (capped), a short tail; names a memory kill.
#
#   gate.sh <label> -- <command...>
#   gate.sh NN.3 -- ./gradlew build -x :webapp:compileProductionExecutableKotlinWasmJsOptimize --max-workers=2
#   gate.sh NN.3-client -- ./gradlew :features:jvmTest --max-workers=2
#   gate.sh NN.3 -- npm test            # any stack: the patterns below are overridable
#
# Env:
#   GATE_LOG_DIR       directory for logs                       (default: build)
#   GATE_FAIL_PATTERN  extended regex of failure lines          (default: Gradle/Kotlin/JUnit/Kotest + generic)
#   GATE_MAX_FAILS     max failure lines printed                (default: 40)
#   GATE_TAIL          tail lines printed                       (default: 15)
#
# Exit status = the command's exit status.
set -uo pipefail

if [[ $# -lt 3 || "$2" != "--" ]]; then
  echo "usage: gate.sh <label> -- <command...>" >&2
  exit 2
fi
label=$1
shift 2

dir=${GATE_LOG_DIR:-build}
mkdir -p "$dir"
log="$dir/gate-${label}.log"
pattern=${GATE_FAIL_PATTERN:-'^e: |^error(\[|:)|FAILED|BUILD FAILED|^> Task .* FAILED|AssertionError|Exception:|^FAIL |✗'}
max_fails=${GATE_MAX_FAILS:-40}
tail_n=${GATE_TAIL:-15}

start=$(date +%s)
"$@" >"$log" 2>&1
status=$?
elapsed=$(( $(date +%s) - start ))

echo "gate ${label}: exit ${status} in ${elapsed}s — log ${log} ($(wc -l <"$log") lines)"

if [[ $status -eq 137 || $status -eq 143 ]] || grep -qE 'OutOfMemoryError|Killed|exit code 137|Daemon .* disappeared' "$log"; then
  echo "gate ${label}: looks like a MEMORY KILL / daemon loss — environment, not code."
  echo "  Re-run once (log the cause); if it repeats, run the agreed constrained gate in parts."
fi

if [[ $status -ne 0 ]]; then
  echo "--- failure lines (max ${max_fails}) ---"
  grep -nE "$pattern" "$log" | head -n "$max_fails"
fi
echo "--- tail ${tail_n} ---"
tail -n "$tail_n" "$log"
exit "$status"
