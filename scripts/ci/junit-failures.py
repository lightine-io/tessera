#!/usr/bin/env python3
"""Lists the failed tests in Gradle's JUnit XML reports as Markdown, for a CI job summary.

Reads every `*.xml` under a `build/test-results/` folder below ROOT (default: the current folder)
and prints, for at most 20 failed or errored test cases, the test class, the test name and the
first line of the failure message, then the total count. Prints nothing when no test failed.

Never prints document data: the SDK's tests use synthetic MRZ data only, and still each message
is cut to its first line and to 200 characters, so a long value cannot be copied out whole.

Run: python3 -I scripts/ci/junit-failures.py [ROOT]
Standard library only. The reports are the build's own output, so ElementTree is enough.
"""

import os
import sys
import xml.etree.ElementTree as ET

MAX_TESTS = 20
MAX_MESSAGE = 200
SKIP_DIRS = {".git", ".gradle", "node_modules"}


def report_files(root):
    """Every JUnit XML file under a build/test-results/ folder, in a stable order."""
    found = []
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
        rel = os.path.relpath(dirpath, root).replace(os.sep, "/")
        if "/build/test-results" not in "/" + rel:
            continue
        found.extend(os.path.join(dirpath, f) for f in sorted(filenames) if f.endswith(".xml"))
    return found


def first_line(text):
    """The first non-empty line, with no newline, cut to MAX_MESSAGE characters."""
    for line in (text or "").splitlines():
        line = line.strip()
        if line:
            return line if len(line) <= MAX_MESSAGE else line[:MAX_MESSAGE - 3] + "..."
    return ""


def failures(root):
    """(class, test, message) for every failed or errored test case, in report order."""
    out = []
    for path in report_files(root):
        try:
            tree = ET.parse(path)
        except (ET.ParseError, OSError):
            continue
        for case in tree.iter("testcase"):
            problem = case.find("failure")
            if problem is None:
                problem = case.find("error")
            if problem is None:
                continue
            message = first_line(problem.get("message")) or first_line(problem.text)
            out.append((case.get("classname", ""), case.get("name", ""), message))
    return out


def code(text):
    """Inline code that a backtick in the text cannot end early."""
    return "`" + text.replace("`", "'") + "`"


def markdown(found):
    if not found:
        return ""
    noun = "test" if len(found) == 1 else "tests"
    lines = ["**%d failing %s**" % (len(found), noun), ""]
    for cls, name, message in found[:MAX_TESTS]:
        line = "- ❌ failed: %s › %s" % (code(cls), code(name))
        if message:
            line += ": " + code(message)
        lines.append(line)
    if len(found) > MAX_TESTS:
        lines.append("- ... and %d more (see the job log)" % (len(found) - MAX_TESTS))
    return "\n".join(lines) + "\n"


def main(argv):
    root = argv[0] if argv else "."
    sys.stdout.write(markdown(failures(root)))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
