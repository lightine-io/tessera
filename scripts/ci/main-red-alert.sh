#!/usr/bin/env bash
# Keeps one GitHub issue in step with the `Pull request and main` workflow (check.yml) on main (TES-395, TES-386): a red run
# opens the issue, or adds a comment to the one already open; the next green run closes it. Nobody
# has to remember to look at main after a merge, and the Kanban meeting picks the issue up.
#
# A cancelled or skipped run (a newer push replaced it) changes nothing.
#
# Input, from the environment: CONCLUSION (success, failure, ...), RUN_URL, SHA, REPO, and
# FAILED_JOBS (job names, one per line; may be empty). GH (default gh) is the GitHub CLI, so a
# test can pass a fake one.
set -euo pipefail

gh_cmd="${GH:-gh}"
label="main-red"
short="${SHA:0:7}"

open_issue=$("$gh_cmd" issue list -R "$REPO" --label "$label" --state open --json number --jq '.[0].number // empty')

case "$CONCLUSION" in
  success)
    if [ -n "$open_issue" ]; then
      "$gh_cmd" issue close "$open_issue" -R "$REPO" --comment "Green again at $short: $RUN_URL"
      echo "Closed #$open_issue: main is green again at $short."
    else
      echo "Main is green at $short; no open issue."
    fi
    ;;
  failure | timed_out)
    jobs="${FAILED_JOBS:-}"
    [ -n "$jobs" ] || jobs="(no job name reported)"
    jobs_md=$(printf '%s\n' "$jobs" | sed 's/^/- /')
    text="The \`Pull request and main\` workflow ended $CONCLUSION on main at $short.

Failed:
$jobs_md

Run: $RUN_URL

Find out whether it is a defect or a refused download, then fix it or run it again. This issue closes by itself when that workflow is green on main again."
    if [ -n "$open_issue" ]; then
      "$gh_cmd" issue comment "$open_issue" -R "$REPO" --body "$text"
      echo "Main is still red: commented on #$open_issue."
    else
      "$gh_cmd" label create "$label" -R "$REPO" --description "The check on main is red" --color d73a4a >/dev/null 2>&1 || true
      "$gh_cmd" issue create -R "$REPO" --label "$label" --title "Main is red: check failed at $short" --body "$text"
      echo "Main is red at $short: opened an issue."
    fi
    ;;
  *)
    echo "Run ended $CONCLUSION at $short; nothing to do."
    ;;
esac
