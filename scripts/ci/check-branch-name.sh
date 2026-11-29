#!/usr/bin/env bash
# A pull request's branch is the kind of change plus the card it serves (.claude/git-workflow.md):
# feature/, fix/, docs/ or chore/, then the card id in capitals (TES-123) or, for an outside
# contributor, the GitHub issue number (123), then an optional lower-case slug.
# Examples: fix/TES-198, chore/TES-400-title-rule, docs/123-typo. Dependabot's branches are exempt.
# The card id in capitals is what the board sync (youtrack-sync.yml) finds in a branch name.
# Reads the branch from HEAD_REF (on CI: github.head_ref).
# Run: HEAD_REF=fix/TES-1 bash scripts/ci/check-branch-name.sh
set -euo pipefail
HEAD_REF="${HEAD_REF:?HEAD_REF must name the branch}"
case "$HEAD_REF" in
  dependabot/*) echo "branch ok (Dependabot): $HEAD_REF"; exit 0 ;;
esac
if [[ "$HEAD_REF" =~ ^(feature|fix|docs|chore)/(TES-[0-9]+|[0-9]+)(-[a-z0-9][a-z0-9.-]*)?$ ]]; then
  echo "branch ok: $HEAD_REF"
else
  echo "::error::Branch '$HEAD_REF' must be feature/, fix/, docs/ or chore/, then the card id (TES-123) or the GitHub issue number, then an optional lower-case slug: for example fix/TES-198-short-name (.claude/git-workflow.md)."
  exit 1
fi
