#!/usr/bin/env bash
# The types module holds types only: no top-level function or property under types/src/
# (.claude/rules/types-module-discipline.md). Run from the repo root: bash scripts/ci/check-types-module.sh
set -e
if git grep -nE '^(public |internal |private )?((inline|suspend|infix|operator|tailrec) )*(fun|val|var) ' -- 'types/src/*.kt'; then
  echo "::error::Top-level function or property in types/ (.claude/rules/types-module-discipline.md)."
  exit 1
fi
