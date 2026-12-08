#!/usr/bin/env bash
# Decides whether a pull request needs the macOS jobs of check.yml (iOS, Maven artifacts) (TES-397).
# A macOS job costs about 7 minutes and is the most common cause of a false red (no runner free), so
# a change that cannot alter what those jobs build or run skips them. `Ready to merge` counts a
# skipped job as passed.
#
# Input: the changed file paths on stdin, one per line (a renamed file's old path too).
# Output: `macos=true` or `macos=false` on stdout (for $GITHUB_OUTPUT), and the reason on stderr.
#
# Skippable files (anything else needs the macOS jobs, so a new kind of file is safe by default):
#   - Markdown anywhere (*.md): no build reads it (there are no Dokka includes)
#   - llms.txt
#   - .claude/ (session rules and skills)
#   - scripts/hooks/ and scripts/test/ (local hooks and their tests; Linux CI runs the tests)
#   - .github/ except workflows/check.yml and actions/ (other workflows, templates, CODEOWNERS)
# An empty list (nothing reported) needs the macOS jobs.
#
# Run: printf 'README.md\n' | bash scripts/ci/needs-macos-checks.sh
set -euo pipefail

count=0
while IFS= read -r path || [ -n "$path" ]; do
  [ -n "$path" ] || continue
  count=$((count + 1))
  case "$path" in
    .github/workflows/check.yml | .github/actions/*) ;;
    *.md | llms.txt | .claude/* | scripts/hooks/* | scripts/test/* | .github/*) continue ;;
  esac
  echo "macOS jobs needed: $path can change what they build or run." >&2
  echo "macos=true"
  exit 0
done

if [ "$count" -eq 0 ]; then
  echo "macOS jobs needed: no changed file was reported." >&2
  echo "macos=true"
else
  echo "macOS jobs skipped: all $count changed files are docs, session rules, hooks or other workflows." >&2
  echo "macos=false"
fi
