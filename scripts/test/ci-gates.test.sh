#!/usr/bin/env bash
# Tests for scripts/ci/which-checks.sh and scripts/ci/runner-capacity-only.sh (TES-397).
# Hermetic: no network; runner-capacity-only.sh gets a fake `gh` that answers from temp files
# (it ignores --jq and returns what the real call would print after the filter).
# Run: bash scripts/test/ci-gates.test.sh
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
which="$here/../ci/which-checks.sh"
capacity="$here/../ci/runner-capacity-only.sh"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
fail=0

# --- which-checks.sh ---
expect_jobs() { # expect_jobs "<jvm android ios maven as t/f>" <label> <paths...>
  local want="$1" label="$2" got
  shift 2
  got=$(printf '%s\n' "$@" | bash "$which" 2>/dev/null | sed -E 's/^[a-z]+=//; s/true/t/; s/false/f/' | tr '\n' ' ')
  [ "$got" = "$want " ] || { echo "  FAIL: $label: got '$got', want '$want'"; fail=1; }
}
#            jvm android ios maven
expect_jobs "f f f f" "docs only" README.md CHANGELOG.md llms.txt
expect_jobs "f f f f" "session rules and hooks" .claude/how-we-work.md scripts/hooks/x.sh scripts/test/x.test.sh
expect_jobs "f f f f" "other workflows and templates" .github/workflows/board-check.yml .github/pull_request_template.md
expect_jobs "t t f f" "Android source set" mrz-core/src/androidMain/kotlin/A.kt README.md
expect_jobs "t t f f" "Android-only module and its API dump" mrz-camera-ui/src/androidMain/kotlin/A.kt emrtd-nfc/api/android/emrtd-nfc.api
expect_jobs "f f t f" "iOS source sets" mrz-core/src/iosMain/kotlin/A.kt emrtd-core/src/nativeInterop/x.def
expect_jobs "f f t f" "iOS-only module and its API dump" mrz-camera-ios/src/iosTest/kotlin/A.kt emrtd-nfc-ios/api/emrtd-nfc-ios.klib.api
expect_jobs "t f f t" "JVM source set" emrtd-pcsc/src/jvmMain/kotlin/A.kt
expect_jobs "t t t f" "Android and iOS together" mrz-camera/src/androidMain/A.kt mrz-camera-ios/src/iosMain/B.kt
expect_jobs "t t t t" "shared code" mrz-core/src/commonMain/kotlin/A.kt
expect_jobs "t t t t" "build file of a one-platform module" mrz-camera/build.gradle.kts
expect_jobs "t t t t" "version catalog" gradle/libs.versions.toml
expect_jobs "t t t t" "check.yml itself" .github/workflows/check.yml
expect_jobs "t t t t" "shared build action" .github/actions/setup-build/action.yml
expect_jobs "t t t t" "CI scripts" scripts/ci/job-summary.py
expect_jobs "t t t t" "an unknown kind of file" tools/photo-bench/results.txt
got=$(printf '' | bash "$which" 2>/dev/null | tr '\n' ' ')
[ "$got" = "jvm=true android=true ios=true maven=true " ] || { echo "  FAIL: empty list: got '$got'"; fail=1; }

# --- runner-capacity-only.sh ---
cat > "$tmp/gh" <<EOF
#!/usr/bin/env bash
case "\$2" in
  */jobs*) cat "$tmp/jobs" ;;
  */check-runs/*/annotations) id="\${2#*check-runs/}"; exec cat "$tmp/ann-\${id%%/*}" ;;
esac
EOF
chmod +x "$tmp/gh"
short_note="The job was not acquired by Runner of type hosted even after multiple attempts"

capacity_says() { # capacity_says <0|1> <label>
  if GH="$tmp/gh" RUN_ID=1 REPO=owner/repo bash "$capacity" 2>/dev/null; then got=0; else got=1; fi
  [ "$got" = "$1" ] || { echo "  FAIL: $2: exit $got, want $1"; fail=1; }
}

printf '11\tcancelled\tiOS\n' > "$tmp/jobs"
printf '%s\n' "$short_note" > "$tmp/ann-11"
capacity_says 0 "one job never got a runner"

printf '11\tcancelled\tiOS\n12\tcancelled\tMaven\n' > "$tmp/jobs"
printf '%s\n' "$short_note" > "$tmp/ann-12"
capacity_says 0 "two jobs never got a runner"

printf '11\tcancelled\tiOS\n13\tfailure\tJVM\n' > "$tmp/jobs"
capacity_says 1 "a real failure next to the shortage"

printf '14\tcancelled\tiOS\n' > "$tmp/jobs"
printf 'The operation was canceled.\n' > "$tmp/ann-14"
capacity_says 1 "cancelled for another reason"

# Longer than the pipe buffer (64 KB): an early match must still decide the result.
printf '16\tcancelled\tiOS\n' > "$tmp/jobs"
{ printf '%s\n' "$short_note"; head -c 200000 /dev/zero | tr '\0' 'x'; } > "$tmp/ann-16"
capacity_says 0 "no runner, with long notes after it"

printf '15\ttimed_out\tiOS\n' > "$tmp/jobs"
capacity_says 1 "a timeout"

: > "$tmp/jobs"
capacity_says 1 "nothing failed"

if [ "$fail" -ne 0 ]; then
  echo "ci-gates tests: FAILED"
  exit 1
fi
echo "ci-gates tests: all passed"
