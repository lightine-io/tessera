#!/usr/bin/env bash
# A pull request carries a CHANGELOG.md entry, or the `no-changelog` label because nothing ships
# (.claude/git-workflow.md). The label moves the board card straight to Done at merge, so a change
# to main sources (any file under */src/*Main/, the same definition as
# scripts/check-no-network-or-logging.py) may not use the label alone (TES-391): the PR body must
# also hold a line starting with `No changelog because:` that gives the reason (a comment-only
# change, for example).
# Reads (all from the pull request as it is now):
#   LABELS         label names, one per line
#   CHANGED_FILES  changed file paths, one per line
#   PR_BODY        the pull request description
# Run: LABELS=no-changelog CHANGED_FILES=README.md PR_BODY= bash scripts/ci/check-changelog-or-label.sh
# Here-strings, not `printf | grep -q`: with pipefail an early grep exit can fail the printf.
set -euo pipefail
LABELS="${LABELS-}"
CHANGED_FILES="${CHANGED_FILES-}"
PR_BODY="${PR_BODY-}"

if grep -qx 'CHANGELOG.md' <<<"$CHANGED_FILES"; then
  echo "CHANGELOG.md touched: ok"
  exit 0
fi
if ! grep -qx 'no-changelog' <<<"$LABELS"; then
  echo "::error::This PR does not touch CHANGELOG.md. Add an [Unreleased] entry, or apply the 'no-changelog' label when nothing ships and say why in the PR description (.claude/git-workflow.md)."
  exit 1
fi
if grep -Eq '^([^/]+/)*src/[^/]*Main/' <<<"$CHANGED_FILES"; then
  if grep -Eq '^No changelog because:[[:space:]]*[^[:space:]]' <<<"${PR_BODY//$'\r'/}"; then
    echo "no-changelog label on a main-source change, with a recorded reason: ok"
    exit 0
  fi
  echo "::error::This PR changes main sources (*/src/*Main/), so the 'no-changelog' label is not enough. Add a CHANGELOG.md entry, or put a line starting 'No changelog because:' and the reason in the PR description (.claude/git-workflow.md)."
  exit 1
fi
echo "no-changelog label, no main sources changed: ok"
