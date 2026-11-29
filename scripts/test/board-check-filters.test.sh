#!/usr/bin/env bash
# Tests for the jq filters that board-check.yml uses to find cards with required content
# missing (scripts/ci/board-missing-*.jq). Hermetic: made-up cards, no network.
# Run: bash scripts/test/board-check-filters.test.sh
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
fail=0
expect() { # expect <name> <actual> <expected>
  if [ "$2" != "$3" ]; then echo "  FAIL: $1: got '$2', expected '$3'"; fail=1; fi
}

cards='[
 {"idReadable":"T-1","description":"> **Outcome**\n> x","customFields":[
   {"name":"Stage","value":{"name":"Options"}},{"name":"Type","value":{"name":"Bug"}},
   {"name":"Platform","value":null},{"name":"Service","value":{"name":"SDK"}},
   {"name":"Goal","value":null},{"name":"Class of service","value":{"name":"Standard"}}]},
 {"idReadable":"T-2","description":null,"customFields":[
   {"name":"Stage","value":{"name":"Staging"}},{"name":"Type","value":null},
   {"name":"Platform","value":{"name":"iOS"}},{"name":"Service","value":{"name":"SDK"}},
   {"name":"Goal","value":null}]},
 {"idReadable":"T-3","description":"Text first.\n> **Outcome**","customFields":[
   {"name":"Stage","value":{"name":"Next"}},{"name":"Type","value":{"name":"Process improvement"}},
   {"name":"Platform","value":{"name":"All"}},{"name":"Service","value":null},
   {"name":"Goal","value":null},{"name":"Class of service","value":{"name":"Intangible"}}]}
]'
missing() { printf '%s' "$cards" | jq -r --arg f "$1" -f "$here/../ci/board-missing-field.jq" | tr '\n' ' '; }

expect "empty Type" "$(missing Type)" "T-2 "
expect "empty Platform" "$(missing Platform)" "T-1 "
# A field the card does not list at all counts as empty.
expect "absent class of service" "$(missing 'Class of service')" "T-2 "
# Goal: every triaged card, process work included.
expect "Goal on every card" "$(printf '%s' "$cards" | jq -r -f "$here/../ci/board-missing-goal.jq" | tr '\n' ' ')" "T-1 T-2 T-3 "
# Outcome: the block must be the first thing in the description.
expect "Outcome block" "$(printf '%s' "$cards" | jq -r -f "$here/../ci/board-missing-outcome.jq" | tr '\n' ' ')" "T-2 T-3 "
# A multi-value field with an empty list is empty; a card with no fields at all lacks every field.
more='[{"idReadable":"T-4","customFields":[{"name":"Platform","value":[]}]},{"idReadable":"T-5"},
 {"idReadable":"T-6","description":"\n> **Outcome**","customFields":[
   {"name":"Stage","value":{"name":"Next"}},{"name":"Service","value":{"name":"SDK"}},{"name":"Goal","value":null}]}]'
expect "empty list and no fields" "$(printf '%s' "$more" | jq -r --arg f Platform -f "$here/../ci/board-missing-field.jq" | tr '\n' ' ')" "T-4 T-5 T-6 "
expect "Goal absent or empty" "$(printf '%s' "$more" | jq -r -f "$here/../ci/board-missing-goal.jq" | tr '\n' ' ')" "T-4 T-5 T-6 "
# A blank line before the block, or no description, is not an Outcome block.
expect "Outcome not first" "$(printf '%s' "$more" | jq -r -f "$here/../ci/board-missing-outcome.jq" | tr '\n' ' ')" "T-4 T-5 T-6 "
# Method: required on product cards (a Service). Area: required except on an epic.
kinds='[{"idReadable":"T-7","customFields":[{"name":"Type","value":{"name":"Epic"}},{"name":"Service","value":{"name":"SDK"}},{"name":"Method","value":{"name":"Chip"}},{"name":"Area","value":null}]},
 {"idReadable":"T-8","customFields":[{"name":"Type","value":{"name":"Bug"}},{"name":"Service","value":{"name":"SDK"}},{"name":"Method","value":null},{"name":"Area","value":null}]},
 {"idReadable":"T-9","customFields":[{"name":"Type","value":{"name":"Process improvement"}},{"name":"Service","value":null},{"name":"Area","value":{"name":"Process"}}]}]'
expect "Method on product cards" "$(printf '%s' "$kinds" | jq -r -f "$here/../ci/board-missing-method.jq" | tr '\n' ' ')" "T-8 "
expect "Area except on epics" "$(printf '%s' "$kinds" | jq -r -f "$here/../ci/board-missing-area.jq" | tr '\n' ' ')" "T-8 "
expect "no cards" "$(printf '[]' | jq -r --arg f Type -f "$here/../ci/board-missing-field.jq")" ""

[ "$fail" -eq 0 ] && echo "board-check-filters: all passed." || exit 1
