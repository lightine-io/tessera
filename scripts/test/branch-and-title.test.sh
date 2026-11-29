#!/usr/bin/env bash
# Tests for scripts/ci/check-branch-name.sh and scripts/ci/check-pr-title.sh. Hermetic.
# Run: bash scripts/test/branch-and-title.test.sh
set -uo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
fail=0
branch() { # branch <name> <0 pass | 1 fail>
  HEAD_REF="$1" bash "$here/../ci/check-branch-name.sh" > /dev/null 2>&1
  [ "$?" = "$2" ] || { echo "  FAIL: branch '$1' expected exit $2"; fail=1; }
}
title() { # title <title> <0|1> [branch]
  TITLE="$1" HEAD_REF="${3:-fix/TES-1}" bash "$here/../ci/check-pr-title.sh" > /dev/null 2>&1
  [ "$?" = "$2" ] || { echo "  FAIL: title '$1' expected exit $2"; fail=1; }
}

branch fix/TES-198 0
branch chore/TES-400-title-rule 0
branch docs/123-typo 0
branch feature/TES-37-sample-app 0
branch dependabot/github_actions/x 0
branch fix/tes-198 1
branch feature/nfc-read-flow 1
branch refactor/TES-1 1
branch chore/TES-400-Title 1
branch claude/abc 1

title "fix(mrz-core): a check digit is read right (TES-1)" 0
title "docs: the guide says what to run (#42)" 0
title "ci(board): one gate decides (TES-396)" 0
title "fix: no card named" 1
title "Fix(mrz-core): capital type (TES-1)" 1
title "fix(mrz-core): key not at the end (TES-1) and more" 1
title "fix(mrz-core): $(printf 'x%.0s' $(seq 1 90)) (TES-1)" 1
title "chore(deps): Bump actions/setup-java" 0 dependabot/github_actions/x

[ "$fail" -eq 0 ] && echo "branch-and-title: all passed." || exit 1
