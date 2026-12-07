#!/usr/bin/env bash
# Tests for scripts/hooks/outward-content-scan.sh. Hermetic: a throwaway project folder.
# Run: bash scripts/test/outward-content-scan.test.sh
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
hook="$here/../hooks/outward-content-scan.sh"
fail=0
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/.claude"
printf '# terms\nexamplecorp\na.b\n' > "$tmp/.claude/private-content-terms.local"
printf 'body names ExampleCorp\n' > "$tmp/body.md"

expect() { # expect <code> <label> <payload>
  local got=0
  printf '%s' "$3" | CLAUDE_PROJECT_DIR="$tmp" bash "$hook" >/dev/null 2>&1 || got=$?
  if [ "$got" != "$1" ]; then echo "  FAIL [$2] want exit $1, got $got"; fail=1; fi
}

expect 2 "gh pr create body with a term" '{"tool_name":"Bash","tool_input":{"command":"gh pr create --body \"for examplecorp\""}}'
expect 2 "gh body file with a term" "{\"tool_name\":\"Bash\",\"tool_input\":{\"command\":\"gh pr create --body-file $tmp/body.md\"}}"
expect 0 "gh read command passes" '{"tool_name":"Bash","tool_input":{"command":"gh pr view 12 examplecorp"}}'
expect 0 "clean gh text passes" '{"tool_name":"Bash","tool_input":{"command":"gh issue comment 3 --body \"looks good\""}}'
expect 0 "terms are fixed strings, not regex" '{"tool_name":"Bash","tool_input":{"command":"gh pr comment 1 --body \"axb\""}}'
expect 2 "YouTrack article write with a term" '{"tool_name":"mcp__youtrack__update_article","tool_input":{"articleId":"TES-A-1","content":"Built for ExampleCorp"}}'
expect 0 "clean YouTrack write passes" '{"tool_name":"mcp__youtrack__create_issue","tool_input":{"summary":"Fix parser"}}'
expect 2 "connector-named YouTrack comment with a term" '{"tool_name":"mcp__fbfda312-140e-4aab-ba54-42fb756f4624__add_issue_comment","tool_input":{"issueId":"TES-1","text":"for ExampleCorp"}}'
expect 0 "clean connector-named YouTrack write passes" '{"tool_name":"mcp__fbfda312-140e-4aab-ba54-42fb756f4624__update_issue","tool_input":{"issueId":"TES-1","summary":"Fix parser"}}'
expect 0 "read tool is not scanned" '{"tool_name":"mcp__youtrack__get_issue","tool_input":{"issueId":"ExampleCorp"}}'
expect 0 "malformed payload fails open" 'not json'

rm "$tmp/.claude/private-content-terms.local"
expect 0 "no terms file: nothing to scan" '{"tool_name":"Bash","tool_input":{"command":"gh pr create --body \"examplecorp\""}}'

# The list of YouTrack write tools lives in two places: the hook matcher in
# .claude/settings.json (which calls decide a scan) and the pattern in the scan script
# (which payloads it reads). A tool in one and not the other escapes the scan.
repo_root=$(cd "$(dirname "$hook")/../.." && pwd)
pattern='mcp__\.\+__\([a-z_|]+\)'
in_settings=$(grep -oE "$pattern" "$repo_root/.claude/settings.json" | sort -u || true)
in_script=$(grep -oE "$pattern" "$hook" | sort -u || true)
if [ -z "$in_settings" ] || [ "$in_settings" != "$in_script" ]; then
  echo "  FAIL [YouTrack write-tool list differs between .claude/settings.json and the scan script]"
  echo "    settings.json: $in_settings"
  echo "    scan script:   $in_script"
  fail=1
fi

if [ "$fail" -eq 0 ]; then echo "ALL PASS"; else echo "FAILURES ABOVE"; exit 1; fi
