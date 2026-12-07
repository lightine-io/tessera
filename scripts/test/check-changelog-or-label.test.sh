#!/usr/bin/env bash
# Tests for scripts/ci/check-changelog-or-label.sh. Hermetic.
# Run: bash scripts/test/check-changelog-or-label.test.sh
set -uo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
fail=0
case_() { # case_ <name> <0|1> <labels> <files> <body>
  LABELS="$3" CHANGED_FILES="$4" PR_BODY="$5" bash "$here/../ci/check-changelog-or-label.sh" > /dev/null 2>&1
  [ "$?" = "$2" ] || { echo "  FAIL: $1 expected exit $2"; fail=1; }
}
main=$'mrz-core/src/commonMain/kotlin/A.kt\nREADME.md'
docs=$'README.md\n.github/workflows/x.yml'

case_ "entry present" 0 "" $'CHANGELOG.md\nmrz-core/src/commonMain/kotlin/A.kt' ""
case_ "label, no main source" 0 "no-changelog" "$docs" ""
case_ "label, test source only" 0 "no-changelog" "mrz-core/src/commonTest/kotlin/ATest.kt" ""
case_ "label, main source, no reason" 1 "no-changelog" "$main" "Some text"
case_ "label, android main source, no reason" 1 "no-changelog" "emrtd-nfc/src/androidMain/kotlin/B.kt" ""
case_ "label, main source, reason line" 0 "no-changelog" "$main" $'Intro\nNo changelog because: KDoc only.'
case_ "label, main source, empty reason" 1 "no-changelog" "$main" "No changelog because:"
case_ "reason line without the label" 1 "" "$main" "No changelog because: KDoc only."
case_ "neither" 1 "bug" "$docs" ""

[ "$fail" -eq 0 ] && echo "check-changelog-or-label: all passed." || exit 1
