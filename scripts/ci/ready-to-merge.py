#!/usr/bin/env python3
"""Decides `Ready to merge` from the results of the jobs it needs, and writes the run overview.

Reads NEEDS, the `toJSON(needs)` of the `Ready to merge` job in check.yml: for each needed job its
`result` (success, failure, cancelled or skipped) and the outputs `title`, `duration` and
`failures` that scripts/ci/job-summary.py wrote. Fails (exit 1) when any needed job failed or was
cancelled, or when no job was reported; passes when every job passed or was skipped. Writes one
verdict line, a table of the jobs with result and time, and the failing tests by name to
$GITHUB_STEP_SUMMARY (stdout when that is not set).

Run: NEEDS='{"check": {"result": "success", "outputs": {}}}' python3 -I scripts/ci/ready-to-merge.py
Standard library only.
"""

import json
import os
import sys

RESULT = {
    "success": "✅ passed",
    "failure": "❌ failed",
    "cancelled": "❌ cancelled",
    "skipped": "⏭️ skipped",
}
BLOCKING = ("failure", "cancelled")


def build(needs):
    """(overview Markdown, passed) for the parsed needs context."""
    jobs = []
    for job_id, job in needs.items():
        job = job if isinstance(job, dict) else {}
        outputs = job.get("outputs") or {}
        jobs.append((outputs.get("title") or job_id, job.get("result") or "unknown",
                     outputs.get("duration") or "", (outputs.get("failures") or "").strip()))
    blocking = [j for j in jobs if j[1] not in ("success", "skipped")]
    passed = bool(jobs) and not blocking

    if not jobs:
        lines = ["## ❌ failed: not ready to merge", "", "No check reported a result."]
    elif passed:
        lines = ["## ✅ passed: ready to merge", "",
                 "Every check in this workflow passed or was skipped."]
    else:
        lines = ["## ❌ failed: not ready to merge", "",
                 "%d of %d checks did not pass: %s." % (
                     len(blocking), len(jobs), ", ".join(j[0] for j in blocking))]
    lines.append("")
    if jobs:
        lines += ["| Check | Result | Time |", "|---|---|---|"]
        for title, result, duration, _ in jobs:
            lines.append("| %s | %s | %s |" % (title, RESULT.get(result, "❌ " + result), duration or "-"))
        lines.append("")
    with_tests = [j for j in jobs if j[3]]
    if with_tests:
        lines += ["### Failing tests", ""]
        for title, _, _, failures in with_tests:
            lines += ["**%s**" % title, "", failures, ""]
    lines += ["Each check's own section in this summary has its steps and the command that repeats it locally. "
              "The changelog check runs in its own workflow (Changelog) and is required next to this one.", ""]
    return "\n".join(lines), passed


def main():
    try:
        needs = json.loads(os.environ.get("NEEDS") or "{}")
    except ValueError:
        needs = {}
    if not isinstance(needs, dict):
        needs = {}
    overview, passed = build(needs)
    target = os.environ.get("GITHUB_STEP_SUMMARY")
    if target:
        with open(target, "a", encoding="utf-8") as f:
            f.write(overview)
    else:
        sys.stdout.write(overview)
    if not passed:
        print("::error title=Not ready to merge::A required check did not pass (see the run summary).")
    return 0 if passed else 1


if __name__ == "__main__":
    sys.exit(main())
