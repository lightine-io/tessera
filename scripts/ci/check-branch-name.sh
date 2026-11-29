#!/usr/bin/env bash
# A pull request's branch starts with feature/, fix/, docs/ or chore/ (.claude/git-workflow.md);
# Dependabot's branches are exempt. Reads the branch from HEAD_REF (on CI: github.head_ref).
# Run: HEAD_REF=fix/TES-1 bash scripts/ci/check-branch-name.sh
set -euo pipefail
HEAD_REF="${HEAD_REF:?HEAD_REF must name the branch}"
case "$HEAD_REF" in
  feature/*|fix/*|docs/*|chore/*|dependabot/*) echo "branch ok: $HEAD_REF" ;;
  *) echo "::error::Branch '$HEAD_REF' must start with feature/, fix/, docs/ or chore/ (.claude/git-workflow.md)."; exit 1 ;;
esac
