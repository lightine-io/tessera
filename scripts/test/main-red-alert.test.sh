#!/usr/bin/env bash
# Tests for scripts/ci/main-red-alert.sh with a fake `gh` that records its calls. Hermetic: no
# network. Run: bash scripts/test/main-red-alert.test.sh
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
script="$here/../ci/main-red-alert.sh"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
fail=0

# The fake answers `issue list` with $tmp/open (an issue number, or nothing) and logs every call.
cat > "$tmp/gh" <<EOF
#!/usr/bin/env bash
echo "\$*" >> "$tmp/calls"
if [ "\$1 \$2" = "issue list" ]; then cat "$tmp/open" 2>/dev/null || true; fi
EOF
chmod +x "$tmp/gh"

run() { # run <conclusion> <open issue number or empty> [failed jobs]
  : > "$tmp/calls"
  printf '%s' "$2" > "$tmp/open"
  GH="$tmp/gh" CONCLUSION="$1" RUN_URL="https://example.test/run/1" SHA="0123456789abcdef" \
    REPO="owner/repo" FAILED_JOBS="${3:-}" bash "$script" > "$tmp/out"
}
has() { grep -q -- "$2" "$tmp/calls" || { echo "  FAIL: $1: no call matching '$2'"; fail=1; }; }
hasnt() { if grep -q -- "$2" "$tmp/calls"; then echo "  FAIL: $1: unexpected call '$2'"; fail=1; fi; }

run failure "" "JVM · builds, format, tests and API checks pass"
has "red, none open: opens an issue" "issue create -R owner/repo --label main-red --title Main is red: check failed at 0123456"
has "red, none open: names the failed job" "- JVM · builds, format, tests and API checks pass"
hasnt "red, none open: no comment" "issue comment"

run failure "42" "iOS · builds, tests, API and framework checks pass"
has "red, one open: comments on it" "issue comment 42"
hasnt "red, one open: no second issue" "issue create"

run success "42"
has "green, one open: closes it" "issue close 42"

run success ""
hasnt "green, none open: does nothing" "issue close"
hasnt "green, none open: opens nothing" "issue create"

run cancelled ""
hasnt "cancelled: opens nothing" "issue create"
hasnt "cancelled: closes nothing" "issue close"

run timed_out "" ""
has "timed out counts as red" "issue create"
has "no job name reported is said so" "(no job name reported)"

[ "$fail" -eq 0 ] && echo "main-red-alert: all passed." || exit 1
