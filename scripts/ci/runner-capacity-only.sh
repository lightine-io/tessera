#!/usr/bin/env bash
# Tells whether a red run of check.yml failed only because GitHub had no runner for a job (TES-397).
# Then the run's jobs never started: GitHub cancels each one with the annotation "The job was not
# acquired by Runner of type hosted even after multiple attempts", and `Ready to merge` fails
# because of it. That is no defect in the change, so the run is worth one more attempt.
#
# Exit 0: every job that did not pass (other than `Ready to merge`) was cancelled with that note.
# Exit 1: anything else (a real failure, a timeout, a job cancelled for another reason, nothing
# failed at all). Prints what it found on stderr.
#
# Input, from the environment: RUN_ID and REPO. GH (default gh) is the GitHub CLI, so a test can
# pass a fake one. Reads the run's latest attempt: GET .../actions/runs/RUN_ID/jobs and, for each
# job that did not pass, GET .../check-runs/JOB_ID/annotations (needs `checks: read`).
set -euo pipefail

gh_cmd="${GH:-gh}"
note="not acquired by Runner"

jobs=$("$gh_cmd" api "repos/$REPO/actions/runs/$RUN_ID/jobs?per_page=100" \
  --jq '.jobs[] | select(.name != "Ready to merge")
        | select(.conclusion == "failure" or .conclusion == "cancelled" or .conclusion == "timed_out")
        | [.id, .conclusion, .name] | @tsv')

if [ -z "$jobs" ]; then
  echo "No job other than Ready to merge failed: not a runner shortage." >&2
  exit 1
fi

while IFS=$'\t' read -r id conclusion name; do
  if [ "$conclusion" != "cancelled" ]; then
    echo "$name ended $conclusion: a real result, not a runner shortage." >&2
    exit 1
  fi
  # Read all the notes first: with pipefail, `gh | grep -q` can fail although the note is there.
  if ! notes=$("$gh_cmd" api "repos/$REPO/check-runs/$id/annotations" --jq '.[].message') || ! grep -q "$note" <<< "$notes"; then
    echo "$name was cancelled for another reason." >&2
    exit 1
  fi
  echo "$name: no runner was free." >&2
done <<< "$jobs"
exit 0
