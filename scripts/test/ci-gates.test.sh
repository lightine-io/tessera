#!/usr/bin/env bash
# Tests for scripts/ci/needs-macos-checks.sh and scripts/ci/runner-capacity-only.sh (TES-397).
# Hermetic: no network; runner-capacity-only.sh gets a fake `gh` that answers from temp files
# (it ignores --jq and returns what the real call would print after the filter).
# Run: bash scripts/test/ci-gates.test.sh
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
needs="$here/../ci/needs-macos-checks.sh"
capacity="$here/../ci/runner-capacity-only.sh"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
fail=0

# --- needs-macos-checks.sh ---
expect_macos() { # expect_macos <true|false> <label> <paths...>
  local want="$1" label="$2" got
  shift 2
  got=$(printf '%s\n' "$@" | bash "$needs" 2>/dev/null)
  [ "$got" = "macos=$want" ] || { echo "  FAIL: $label: got '$got', want macos=$want"; fail=1; }
}
expect_macos false "docs only" README.md CHANGELOG.md llms.txt
expect_macos false "session rules and hooks" .claude/how-we-work.md scripts/hooks/x.sh scripts/test/x.test.sh
expect_macos false "other workflows and templates" .github/workflows/board-check.yml .github/pull_request_template.md
expect_macos true "main source" README.md mrz-core/src/commonMain/kotlin/A.kt
expect_macos true "build file" gradle/libs.versions.toml
expect_macos true "check.yml itself" .github/workflows/check.yml
expect_macos true "shared build action" .github/actions/setup-build/action.yml
expect_macos true "CI scripts" scripts/ci/job-summary.py
expect_macos true "release script" scripts/check-ios-framework-symbols.sh
got=$(printf '' | bash "$needs" 2>/dev/null)
[ "$got" = "macos=true" ] || { echo "  FAIL: empty list: got '$got', want macos=true"; fail=1; }

# --- runner-capacity-only.sh ---
cat > "$tmp/gh" <<EOF
#!/usr/bin/env bash
case "\$2" in
  */jobs*) cat "$tmp/jobs" ;;
  */check-runs/*/annotations) id="\${2#*check-runs/}"; cat "$tmp/ann-\${id%%/*}" 2>/dev/null || true ;;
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

printf '15\ttimed_out\tiOS\n' > "$tmp/jobs"
capacity_says 1 "a timeout"

: > "$tmp/jobs"
capacity_says 1 "nothing failed"

if [ "$fail" -ne 0 ]; then
  echo "ci-gates tests: FAILED"
  exit 1
fi
echo "ci-gates tests: all passed"
