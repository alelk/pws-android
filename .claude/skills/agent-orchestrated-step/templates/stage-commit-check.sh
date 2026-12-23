#!/usr/bin/env bash
# Before committing a stage of an orchestrated run: what is staged must be the stage's, and nothing
# changed may be left behind silently.
#
#   git add -A                                  # or stage deliberately
#   stage-commit-check.sh build/owned-NN.k.txt [--leave <glob>]...
#
# Ownership file: one bash glob per line (`*` also matches `/`), `#` comments, blank lines ignored.
# A line starting with `@` is a SHARED file the orchestrator changed in this stage on a request:
# allowed in the commit and listed so the commit message can name it.
#
# Fails (exit 1) when:
#   1. a changed or untracked path is not staged and not named by --leave  (the "committed without deploy/" defect)
#   2. a staged path matches no ownership line                            (a stray write or a shared file touched)
# Paths excluded by .gitignore / .git/info/exclude (the run log) are not considered.
set -euo pipefail

if [[ $# -lt 1 ]]; then
  echo "usage: stage-commit-check.sh <ownership-file> [--leave <glob>]..." >&2
  exit 2
fi
own_file=$1
shift
[[ -f "$own_file" ]] || { echo "no ownership file: $own_file" >&2; exit 2; }

leave=()
while [[ $# -gt 0 ]]; do
  case "$1" in
    --leave) leave+=("$2"); shift 2 ;;
    *) echo "unknown argument: $1" >&2; exit 2 ;;
  esac
done

owned=()
shared=()
while IFS= read -r line || [[ -n "$line" ]]; do
  line="${line%%#*}"
  line="${line#"${line%%[![:space:]]*}"}"; line="${line%"${line##*[![:space:]]}"}"   # trim
  [[ -z "$line" ]] && continue
  if [[ "$line" == @* ]]; then shared+=("${line#@}"); else owned+=("$line"); fi
done <"$own_file"

matches_any() {   # path, globs...
  local p=$1; shift
  local g
  for g in "$@"; do
    # shellcheck disable=SC2053  # glob match is intended
    [[ "$p" == $g ]] && return 0
  done
  return 1
}

cd "$(git rev-parse --show-toplevel)"
fail=0

# 1. leftovers: modified (unstaged) + untracked, not excluded
mapfile -t leftovers < <( { git -c core.quotePath=false diff --name-only; git -c core.quotePath=false ls-files --others --exclude-standard; } | sort -u )
bad_left=()
for p in "${leftovers[@]}"; do
  [[ -z "$p" ]] && continue
  if [[ ${#leave[@]} -gt 0 ]] && matches_any "$p" "${leave[@]}"; then continue; fi
  bad_left+=("$p")
done
if [[ ${#bad_left[@]} -gt 0 ]]; then
  echo "LEFT BEHIND (changed but not staged; stage them or pass --leave with a reason in the log):"
  printf '  %s\n' "${bad_left[@]}"
  fail=1
fi

# 2. staged paths outside ownership
mapfile -t staged < <(git -c core.quotePath=false diff --cached --name-only)
if [[ ${#staged[@]} -eq 0 ]]; then
  echo "nothing staged"
  exit 1
fi
outside=()
shared_hit=()
for p in "${staged[@]}"; do
  if [[ ${#shared[@]} -gt 0 ]] && matches_any "$p" "${shared[@]}"; then shared_hit+=("$p"); continue; fi
  if [[ ${#owned[@]} -gt 0 ]] && matches_any "$p" "${owned[@]}"; then continue; fi
  outside+=("$p")
done
if [[ ${#outside[@]} -gt 0 ]]; then
  echo "OUTSIDE OWNERSHIP (staged, matched by no line of $own_file):"
  printf '  %s\n' "${outside[@]}"
  fail=1
fi
if [[ ${#shared_hit[@]} -gt 0 ]]; then
  echo "shared files in this commit (orchestrator, on request):"
  printf '  %s\n' "${shared_hit[@]}"
fi

if [[ $fail -eq 0 ]]; then
  echo "ok: ${#staged[@]} staged, all owned or shared-on-request; nothing left behind."
fi
exit "$fail"
