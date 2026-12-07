#!/usr/bin/env bash
# Runs on your machine what the Linux CI jobs run (check.yml): the repository rules and their
# script tests (`Change · repository rules hold`), the JVM job's Gradle command and the Android
# job's Gradle command. Stops at the first failure and prints which check failed and the command
# that repeats it. Needs no GitHub variables; a check that needs something only CI or a set-up
# machine has is skipped with the reason. The macOS jobs (iOS, Maven artifacts) are not run here.
#
# Run from the repo root:
#   bash scripts/ci/local-check.sh            everything below, in this order
#   bash scripts/ci/local-check.sh rules      the repository rules only (seconds)
#   bash scripts/ci/local-check.sh jvm        ./gradlew check
#   bash scripts/ci/local-check.sh android    the Android job's tasks (needs the Android SDK)
#   bash scripts/ci/local-check.sh --list     print the checks and their commands, run nothing
#
# The commands match check.yml step for step; scripts/test/local-check.test.sh fails when they drift.
set -uo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/../.." || exit 1

ANDROID_TASKS="compileAndroidMain lintAndroidMain :mrz-camera:testAndroidHostTest :mrz-camera-ui:testAndroidHostTest :types:testAndroidHostTest :mrz-core:testAndroidHostTest :telemetry:testAndroidHostTest :mrz-ocr-core:testAndroidHostTest :emrtd-core:testAndroidHostTest :emrtd-nfc:testAndroidHostTest :mrz-camera:verifyMlKitBundledModel"

listing=0
group="all"
case "${1:-}" in
  --list) listing=1 ;;
  "" | all) ;;
  rules | jvm | android) group="$1" ;;
  *) echo "Usage: bash scripts/ci/local-check.sh [rules|jvm|android|--list]" >&2; exit 2 ;;
esac

# check <name> <command>: runs the command; on failure says which check failed and how to repeat it.
check() {
  if [ "$listing" -eq 1 ]; then
    printf '%s\t%s\n' "$1" "$2"
    return 0
  fi
  echo "==> $1"
  if ! bash -c "$2"; then
    echo
    echo "FAILED: $1"
    echo "Repeat it with: $2"
    exit 1
  fi
}

# skip <name> <reason>
skip() {
  [ "$listing" -eq 1 ] && return 0
  echo "==> $1: skipped, $2"
}

rules() {
  local branch
  branch="$(git rev-parse --abbrev-ref HEAD 2>/dev/null || echo HEAD)"
  if [ "$listing" -eq 1 ]; then
    check "branch name" "HEAD_REF=<branch> bash scripts/ci/check-branch-name.sh"
  elif [ "$branch" = "main" ] || [ "$branch" = "HEAD" ]; then
    skip "branch name" "on $branch, not a pull request branch"
  else
    check "branch name" "HEAD_REF='$branch' bash scripts/ci/check-branch-name.sh"
  fi
  check "hook and script tests" "bash scripts/ci/run-script-tests.sh"
  check "no real document data (MRZ guard)" "bash scripts/hooks/private-content-scan.sh --mrz-only"
  check "no network or logging calls in main sources" "python3 -I scripts/check-no-network-or-logging.py"
  check "no binary chip files in eMRTD test resources" "bash scripts/ci/check-no-chip-binaries.sh"
  check "documentation pointers" "python3 -I scripts/ci/check-docs.py pointers"
  check "documentation style" "python3 -I scripts/ci/check-docs.py style"
  check "Markdown links" "bash scripts/ci/check-markdown-links.sh"
  check "no Python cache files" "bash scripts/ci/check-no-python-cache.sh"
  check "types module holds types only" "bash scripts/ci/check-types-module.sh"
  check "no crypto library types in the public API" "bash scripts/ci/check-no-crypto-in-api.sh"
  # The same test as check.yml, written without double quotes so the docs pointer check does not
  # read a quoted word after the file name as a section name.
  check "size cap of CLAUDE.md (200 lines)" 'lines=$(wc -l < CLAUDE.md); echo CLAUDE.md: $lines lines, cap 200; test $lines -le 200'
}

jvm() {
  check "JVM: gradle check" "./gradlew check"
}

android() {
  local sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  if [ "$listing" -eq 0 ] && [ -z "$sdk" ] && ! grep -qs '^sdk.dir=' local.properties; then
    skip "Android: gradle tasks" "no Android SDK found (set ANDROID_HOME, or sdk.dir in local.properties)"
    return 0
  fi
  check "Android: gradle tasks" "./gradlew $ANDROID_TASKS"
}

case "$group" in
  all) rules; jvm; android ;;
  rules) rules ;;
  jvm) jvm ;;
  android) android ;;
esac
[ "$listing" -eq 1 ] || echo "All local checks passed."
