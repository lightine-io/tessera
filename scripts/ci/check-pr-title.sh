#!/usr/bin/env bash
# A pull request's title becomes the squash commit on main, so it is short and names the card it
# serves (.claude/git-workflow.md): `type(scope): subject (TES-123)`, or `(#123)` for an outside
# contributor's GitHub issue, at most 100 characters. Dependabot's titles are exempt.
# Reads TITLE and HEAD_REF (on CI: the pull request's title and github.head_ref).
# Run: TITLE='fix(mrz-core): a check digit is read right (TES-1)' HEAD_REF=fix/TES-1 bash scripts/ci/check-pr-title.sh
set -euo pipefail
TITLE="${TITLE:?TITLE must hold the pull request title}"
case "${HEAD_REF:-}" in
  dependabot/*) echo "title ok (Dependabot)"; exit 0 ;;
esac
fail=0
if ! [[ "$TITLE" =~ ^[a-z]+(\([a-z0-9._/-]+\))?:\ .+\ \((TES-[0-9]+|#[0-9]+)\)$ ]]; then
  echo "::error::The title must read 'type(scope): subject (TES-123)', with the card id, or (#123) for a GitHub issue, at the end (.claude/git-workflow.md)."
  fail=1
fi
if [ "${#TITLE}" -gt 100 ]; then
  echo "::error::The title has ${#TITLE} characters; keep it to 100 or fewer. It becomes the commit title on main."
  fail=1
fi
[ "$fail" -eq 0 ] && echo "title ok: $TITLE"
exit "$fail"
