#!/usr/bin/env bash
# A cache file carries local machine paths and stays in public history once merged.
# .gitignore covers the folder, but a forced add still gets through.
# Run from the repo root: bash scripts/ci/check-no-python-cache.sh
set -e
if git ls-files | grep -E '(^|/)__pycache__/|\.py[co]$'; then
  echo "::error::Python cache files are tracked (listed above). Remove them with: git rm --cached <file>"
  exit 1
fi
