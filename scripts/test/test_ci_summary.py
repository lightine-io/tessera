#!/usr/bin/env python3
"""Tests for the run summary scripts: scripts/ci/junit-failures.py, job-summary.py and
ready-to-merge.py. Hermetic: made-up JUnit reports in throwaway folders, no network.

Run: python3 -I scripts/test/test_ci_summary.py
"""

import importlib.util
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
CI = os.path.join(HERE, "..", "ci")


def load(name, file):
    spec = importlib.util.spec_from_file_location(name, os.path.join(CI, file))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


junit = load("junit_failures", "junit-failures.py")
job = load("job_summary", "job-summary.py")
ready = load("ready_to_merge", "ready-to-merge.py")

PASSING = """<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="io.example.ParserTest" tests="2" failures="0" errors="0">
  <testcase name="parses a line" classname="io.example.ParserTest" time="0.01"/>
  <testcase name="rejects a short line" classname="io.example.ParserTest" time="0.01"/>
</testsuite>
"""

FAILING = """<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="io.example.CheckDigitTest" tests="3" failures="1" errors="1">
  <testcase name="computes the digit" classname="io.example.CheckDigitTest" time="0.01">
    <failure message="expected:&lt;7&gt; but was:&lt;3&gt;&#10;second line" type="AssertionError">stack</failure>
  </testcase>
  <testcase name="reads `odd` input" classname="io.example.CheckDigitTest" time="0.01">
    <error type="IllegalStateException">boom on the first line
at io.example.CheckDigit.read</error>
  </testcase>
  <testcase name="passes" classname="io.example.CheckDigitTest" time="0.01"/>
</testsuite>
"""


def tree(files):
    root = tempfile.mkdtemp()
    for rel, text in files.items():
        path = os.path.join(root, rel)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8") as f:
            f.write(text)
    return root


class JunitFailures(unittest.TestCase):
    def tearDown(self):
        shutil.rmtree(self.root, ignore_errors=True)

    def test_passing_reports_print_nothing(self):
        self.root = tree({"mrz-core/build/test-results/jvmTest/TEST-a.xml": PASSING})
        self.assertEqual(junit.markdown(junit.failures(self.root)), "")

    def test_failures_and_errors_are_listed_with_the_first_line(self):
        self.root = tree({"mrz-core/build/test-results/jvmTest/TEST-a.xml": PASSING,
                          "types/build/test-results/jvmTest/TEST-b.xml": FAILING})
        out = junit.markdown(junit.failures(self.root))
        self.assertIn("**2 failing tests**", out)
        self.assertIn("- ❌ failed: `io.example.CheckDigitTest` › `computes the digit`: `expected:<7> but was:<3>`", out)
        self.assertNotIn("second line", out)
        self.assertIn("`reads 'odd' input`: `boom on the first line`", out)

    def test_reports_outside_test_results_are_ignored(self):
        self.root = tree({"mrz-core/build/reports/TEST-b.xml": FAILING})
        self.assertEqual(junit.failures(self.root), [])

    def test_at_most_twenty_tests_and_long_messages_are_cut(self):
        cases = "".join('<testcase name="t%d" classname="C"><failure message="%s"/></testcase>' % (i, "x" * 500)
                        for i in range(25))
        self.root = tree({"m/build/test-results/jvmTest/TEST-c.xml": "<testsuite>%s</testsuite>" % cases})
        out = junit.markdown(junit.failures(self.root))
        self.assertIn("**25 failing tests**", out)
        self.assertEqual(out.count("- ❌ failed:"), 20)
        self.assertIn("... and 5 more", out)
        self.assertNotIn("x" * 198, out)

    def test_a_broken_report_is_skipped(self):
        self.root = tree({"m/build/test-results/jvmTest/TEST-d.xml": "<testsuite><testcase"})
        self.assertEqual(junit.failures(self.root), [])


class JobSummary(unittest.TestCase):
    def test_a_passing_job_with_steps_and_command(self):
        steps = json.dumps({"branch-name": {"outcome": "success"}, "no-python-cache": {"outcome": "skipped"}})
        text, outputs = job.build({"JOB_TITLE": "Change · repository rules hold", "JOB_STATUS": "success",
                                   "JOB_STARTED": "1000", "STEPS": steps, "REPEAT": "bash scripts/ci/local-check.sh"},
                                  now=1125)
        self.assertIn("### ✅ passed: Change · repository rules hold", text)
        self.assertIn("Took 2 min 5 s", text)
        self.assertIn("| branch name | ✅ passed |", text)
        self.assertIn("| no python cache | ⏭️ skipped |", text)
        self.assertIn("Repeat it locally: `bash scripts/ci/local-check.sh`", text)
        self.assertEqual(outputs, {"title": "Change · repository rules hold", "duration": "2 min 5 s", "failures": ""})

    def test_a_failed_job_without_a_start_time(self):
        text, outputs = job.build({"JOB_TITLE": "X", "JOB_STATUS": "failure"})
        self.assertIn("### ❌ failed: X", text)
        self.assertNotIn("Took", text)
        self.assertEqual(outputs["duration"], "")

    def test_outputs_use_the_delimiter_form(self):
        root = tempfile.mkdtemp()
        try:
            path = os.path.join(root, "out")
            job.write_outputs(path, {"failures": "a\nb"})
            with open(path, encoding="utf-8") as f:
                lines = f.read().splitlines()
            self.assertTrue(lines[0].startswith("failures<<EOF_"))
            self.assertEqual(lines[1:3], ["a", "b"])
            self.assertEqual(lines[3], lines[0].split("<<")[1])
        finally:
            shutil.rmtree(root)


def needs(**jobs):
    return {k: {"result": v[0], "outputs": v[1] if len(v) > 1 else {}} for k, v in jobs.items()}


class ReadyToMerge(unittest.TestCase):
    def test_all_passed_or_skipped_passes(self):
        text, passed = ready.build(needs(check=("success", {"title": "JVM", "duration": "2 min 0 s"}),
                                         android=("skipped",)))
        self.assertTrue(passed)
        self.assertIn("## ✅ passed: ready to merge", text)
        self.assertIn("| JVM | ✅ passed | 2 min 0 s |", text)
        self.assertIn("| android | ⏭️ skipped | - |", text)

    def test_a_failure_or_cancel_fails_and_lists_tests(self):
        text, passed = ready.build(needs(check=("failure", {"title": "JVM", "failures": "**1 failing test**\n\n- t"}),
                                         ios=("cancelled", {"title": "iOS"}), repo=("success",)))
        self.assertFalse(passed)
        self.assertIn("## ❌ failed: not ready to merge", text)
        self.assertIn("2 of 3 checks did not pass: JVM, iOS.", text)
        self.assertIn("### Failing tests", text)
        self.assertIn("**JVM**", text)

    def test_no_jobs_fails(self):
        self.assertFalse(ready.build({})[1])

    def test_exit_code(self):
        script = os.path.join(CI, "ready-to-merge.py")
        env = {"PATH": os.environ.get("PATH", ""), "NEEDS": json.dumps(needs(a=("success",)))}
        self.assertEqual(subprocess.run([sys.executable, "-I", script], env=env, capture_output=True).returncode, 0)
        env["NEEDS"] = json.dumps(needs(a=("success",), b=("failure",)))
        self.assertEqual(subprocess.run([sys.executable, "-I", script], env=env, capture_output=True).returncode, 1)


if __name__ == "__main__":
    unittest.main(verbosity=1)
