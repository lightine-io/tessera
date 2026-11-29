#!/usr/bin/env python3
"""Writes one CI job's section of the run summary, and hands its result to `Ready to merge`.

The last step of every pull-request job in check.yml runs this with `if: always()`. It appends
to $GITHUB_STEP_SUMMARY: the result and time of the job, a table of the steps that have an `id`
(the checks, by name), the failing tests from the JUnit reports when TEST_RESULTS is "true", and
the local command that repeats the job. It writes the job outputs `title`, `duration` and
`failures` to $GITHUB_OUTPUT, which the `Ready to merge` job reads to write the overview.

Settings (environment): JOB_TITLE (the job's name), JOB_STATUS (`job.status`: success, failure
or cancelled), JOB_STARTED (Unix seconds, written by the job's first step; optional), STEPS
(`toJSON(steps)`; optional), TEST_RESULTS ("true" to list failing tests), REPEAT (the local
command), GITHUB_STEP_SUMMARY and GITHUB_OUTPUT (files; left out, the text goes to stdout).

Run: python3 -I scripts/ci/job-summary.py   (standard library only)
"""

import importlib.util
import json
import os
import sys
import time
import uuid

HERE = os.path.dirname(os.path.abspath(__file__))
# One icon per outcome, always next to the word (the run page reads without the icon too).
RESULT = {
    "success": "✅ passed",
    "failure": "❌ failed",
    "cancelled": "❌ cancelled",
    "skipped": "⏭️ skipped",
}


def result_words(status):
    return RESULT.get(status or "", "❌ " + (status or "unknown"))


def duration_words(seconds):
    if seconds is None or seconds < 0:
        return ""
    minutes, seconds = divmod(int(seconds), 60)
    return "%d min %d s" % (minutes, seconds) if minutes else "%d s" % seconds


def junit_markdown(root="."):
    spec = importlib.util.spec_from_file_location("junit_failures", os.path.join(HERE, "junit-failures.py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module.markdown(module.failures(root))


def step_rows(steps_json):
    """Rows for the steps that carry an id: `no-python-cache` reads as `no python cache`."""
    try:
        steps = json.loads(steps_json or "{}")
    except ValueError:
        return []
    rows = []
    for step_id, step in steps.items():
        if isinstance(step, dict):
            rows.append((step_id.replace("-", " ").replace("_", " "), result_words(step.get("outcome"))))
    return rows


def build(env, now=None):
    """(summary Markdown, outputs dict) for the job described by env."""
    title = env.get("JOB_TITLE", "") or "this job"
    status = env.get("JOB_STATUS", "")
    started = env.get("JOB_STARTED", "")
    now = time.time() if now is None else now
    duration = duration_words(now - int(started)) if started.isdigit() else ""

    lines = ["### %s: %s" % (result_words(status), title), ""]
    if duration:
        lines += ["Took %s, from the first step to this summary." % duration, ""]
    rows = step_rows(env.get("STEPS", ""))
    if rows:
        lines += ["| Check | Result |", "|---|---|"]
        lines += ["| %s | %s |" % row for row in rows]
        lines.append("")
    failures = junit_markdown() if env.get("TEST_RESULTS") == "true" else ""
    if failures:
        lines += [failures]
    elif env.get("TEST_RESULTS") == "true" and status != "success":
        lines += ["No failed test in the JUnit reports: the failure is outside the tests (see the step marked failed in the log).", ""]
    repeat = env.get("REPEAT", "")
    if repeat:
        lines += ["Repeat it locally: `%s`" % repeat, ""]
    outputs = {"title": title, "duration": duration, "failures": failures.strip()}
    return "\n".join(lines) + "\n", outputs


def write_outputs(path, outputs):
    """Multi-line values use the delimiter form GitHub documents for $GITHUB_OUTPUT."""
    with open(path, "a", encoding="utf-8") as f:
        for key, value in outputs.items():
            delimiter = "EOF_" + uuid.uuid4().hex
            f.write("%s<<%s\n%s\n%s\n" % (key, delimiter, value, delimiter))


def main():
    summary, outputs = build(os.environ)
    target = os.environ.get("GITHUB_STEP_SUMMARY")
    if target:
        with open(target, "a", encoding="utf-8") as f:
            f.write(summary)
    else:
        sys.stdout.write(summary)
    if os.environ.get("GITHUB_OUTPUT"):
        write_outputs(os.environ["GITHUB_OUTPUT"], outputs)
    return 0


if __name__ == "__main__":
    sys.exit(main())
