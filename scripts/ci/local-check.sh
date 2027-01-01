#!/usr/bin/env bash
# Runs on your machine what the Linux CI jobs run (check.yml): the repository rules and their
# script tests (`Change · repository rules hold`), the JVM job's Gradle command and the Android
# job's Gradle command; the `ios` group runs the iOS job on a Mac. Stops at the first failure and prints which check failed and the command
# that repeats it. Needs no GitHub variables; a check that needs something only CI or a set-up
# machine has is skipped with the reason. The Maven artifacts job is not run here, and the iOS job
# only when you ask for `ios` (10 to 20 minutes, so it is not in `all`).
#
# Run from the repo root:
#   bash scripts/ci/local-check.sh            everything below, in this order
#   bash scripts/ci/local-check.sh rules      the repository rules only (seconds)
#   bash scripts/ci/local-check.sh jvm        ./gradlew check
#   bash scripts/ci/local-check.sh android    the Android job's tasks (needs the Android SDK)
#   bash scripts/ci/local-check.sh ios        the iOS job: its Gradle tasks, then the iOS 15 symbols
#                                             check (macOS with Xcode only; not part of `all`)
#   bash scripts/ci/local-check.sh --list     print all the checks, `ios` included, and their commands, run nothing
#
# Clean builds: Gradle reuses earlier results, so a run can pass here where CI (which starts from
# empty build folders) fails, for example when an opt-in mark in one module makes another
# module's tests stop compiling (#459). `--clean` adds `--rerun-tasks` to every Gradle call:
# every task runs again and none is taken from the up-to-date check or the build cache, while
# downloaded dependencies and Kotlin/Native toolchains stay (a `clean` task would delete build
# folders and still reuse the build cache, and costs more for the same effect). The script turns
# `--clean` on by itself when the branch changes build files (`*.gradle.kts`, `gradle/`,
# `build-logic/`) or adds or removes an opt-in line (`OptIn`, `RequiresOptIn`, `optIn(`)
# compared with origin/main, uncommitted changes included. `--no-clean` turns that off.
# Costs about 75 s more for `./gradlew check`.
#   bash scripts/ci/local-check.sh --clean jvm
#
# The commands match check.yml step for step; scripts/test/local-check.test.sh fails when they drift.
set -uo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/../.." || exit 1

ANDROID_TASKS="compileAndroidMain lintAndroidMain :mrz-camera:testAndroidHostTest :mrz-camera-ui:testAndroidHostTest :types:testAndroidHostTest :mrz-core:testAndroidHostTest :telemetry:testAndroidHostTest :mrz-ocr-core:testAndroidHostTest :emrtd-core:testAndroidHostTest :emrtd-nfc:testAndroidHostTest :mrz-camera:verifyMlKitBundledModel"

IOS_TASKS="iosSimulatorArm64Test compileKotlinIosArm64 :mrz-camera-ios:assembleTesseraCoreDebugXCFramework :mrz-camera-ios:checkTesseraFrameworkHeader :mrz-camera-ios:checkKotlinAbi :emrtd-nfc-ios:checkKotlinAbi :emrtd-core:checkKotlinAbi :mrz-camera-ios:checkOpenSslSymbolClash"
IOS_SYMBOLS="scripts/check-ios-framework-symbols.sh mrz-camera-ios/build/XCFrameworks/debug/TesseraCore.xcframework"

listing=0
group="all"
clean=auto
for arg in "$@"; do
  case "$arg" in
    --list) listing=1 ;;
    --clean) clean=yes ;;
    --no-clean) clean=no ;;
    all | rules | jvm | android | ios) group="$arg" ;;
    *) echo "Usage: bash scripts/ci/local-check.sh [--clean|--no-clean] [rules|jvm|android|ios|--list]" >&2; exit 2 ;;
  esac
done

# Does the branch change what a clean build would notice? Build files, or an opt-in line.
# grep -q reads from `< <(...)`, not a pipe: with pipefail its early exit fails git on a long diff.
needs_clean() {
  git rev-parse --verify -q origin/main > /dev/null || return 1
  grep -Eq '(\.gradle\.kts$|^gradle/|^build-logic/)' < <(git diff --name-only origin/main 2> /dev/null) && return 0
  grep -Eq 'OptIn|optIn\(' < <(git diff -U0 origin/main -- '*.kt' 2> /dev/null | grep -E '^[+-][^+-]')
}

gradle_flags=""
if [ "$listing" -eq 0 ]; then
  if [ "$clean" = auto ] && needs_clean; then
    clean=yes
    echo "The branch changes build files or an opt-in mark: running Gradle with --rerun-tasks (--no-clean turns this off)."
  fi
  [ "$clean" = yes ] && gradle_flags="--rerun-tasks "
fi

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
  check "JVM: gradle check" "./gradlew ${gradle_flags}check"
}

android() {
  local sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  if [ "$listing" -eq 0 ] && [ -z "$sdk" ] && ! grep -qs '^sdk.dir=' local.properties; then
    skip "Android: gradle tasks" "no Android SDK found (set ANDROID_HOME, or sdk.dir in local.properties)"
    return 0
  fi
  check "Android: gradle tasks" "./gradlew ${gradle_flags}$ANDROID_TASKS"
}

# The iOS job: its Gradle step, then its symbols step, as in check.yml (job ios-compile).
ios() {
  if [ "$listing" -eq 0 ]; then
    if [ "$(uname -s)" != "Darwin" ]; then
      skip "iOS: gradle tasks and framework symbols" "not macOS"
      return 0
    fi
    local dev
    dev="$(xcode-select -p 2> /dev/null)"
    if [ -z "$dev" ] || [ ! -d "$dev/Platforms/iPhoneOS.platform" ]; then
      skip "iOS: gradle tasks and framework symbols" "Xcode is not installed or not selected (xcode-select -p)"
      return 0
    fi
  fi
  check "iOS: gradle tasks" "./gradlew ${gradle_flags}$IOS_TASKS"
  check "iOS: framework symbols" "$IOS_SYMBOLS"
}

case "$group" in
  all) rules; jvm; android; [ "$listing" -eq 1 ] && ios ;; # `ios` is only listed, not run, by `all`
  ios) ios ;;
  rules) rules ;;
  jvm) jvm ;;
  android) android ;;
esac
[ "$listing" -eq 1 ] || echo "All local checks passed."
