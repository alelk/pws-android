#!/usr/bin/env python3
"""The gate of pws-android in the agent sandbox (linux-arm64), where Robolectric tests cannot run.

  tools/sandbox-gate.py <stage> [extra gradle args]     → .gate/android-<stage>.log

Runs `./gradlew build` without the signed release variants and compares the failed test classes with
tools/sandbox-gate-known-failures.txt. Exit code 0: nothing failed except classes of that list. On any other machine the gate is the
command of AGENTS.md §2.
"""
import pathlib
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parent.parent
MOVED_BUILD = pathlib.Path("/home/agent/gradle-out/build")  # the sandbox keeps build/ of every module out of the mounted tree
SIGNED = ["assembleRuRelease", "assembleRustoreRelease", "assembleUkRelease", "assembleFullRelease"]
UNIT_TEST_TASK = re.compile(r":test\w+UnitTest$")


def known_failures():
    known = {}
    for line in (ROOT / "tools/sandbox-gate-known-failures.txt").read_text().splitlines():
        if line and not line.startswith("#"):
            module, classes = line.split(": ", 1)
            known[module] = {c.strip() for c in classes.split(",")}
    return known


def failed_classes(since):
    """{module: {class}} of the reports this run wrote."""
    build = MOVED_BUILD if MOVED_BUILD.is_dir() else ROOT
    failed = {}
    for report in build.glob("**/test-results/*/TEST-*.xml"):
        if report.stat().st_mtime < since:
            continue
        suite = ET.parse(report).getroot()
        if int(suite.get("failures", 0)) + int(suite.get("errors", 0)):
            module = [p for p in report.relative_to(build).parts[:-3] if p != "build"]
            failed.setdefault(":" + ":".join(module), set()).add(suite.get("name").split(".")[-1])
    return failed


def main():
    if len(sys.argv) < 2 or sys.argv[1].startswith("-"):
        sys.exit(__doc__)
    log = ROOT / ".gate" / f"android-{sys.argv[1]}.log"
    log.parent.mkdir(exist_ok=True)
    started = time.time()
    skipped = [arg for task in SIGNED for arg in ("-x", task)]
    with log.open("w") as out:
        code = subprocess.run(["./gradlew", "build", "--continue", *skipped, *sys.argv[2:]], cwd=ROOT, stdout=out, stderr=subprocess.STDOUT).returncode

    text = re.sub(r"\x1b\[[0-9;]*m", "", log.read_text(errors="replace"))
    tasks = re.findall(r"^> Task (\S+) FAILED", text, re.M)
    known, failed = known_failures(), failed_classes(started)
    unexpected = [f"{module} {name}" for module, names in sorted(failed.items()) for name in sorted(names - known.get(module, set()))]
    unexpected += [f"task {task}" for task in tasks if not UNIT_TEST_TASK.search(task)]
    unexpected += [f"task {task}: no report of a failed test" for task in tasks if UNIT_TEST_TASK.search(task) and task.rsplit(":", 1)[0] not in failed]
    if code and not tasks:
        unexpected.append("Gradle failed before any task: " + "; ".join(re.findall(r"\* What went wrong:\n(.*)", text)))
    if not re.search(r"^BUILD (SUCCESSFUL|FAILED)", text, re.M):
        unexpected.append("the build did not finish (did the Gradle daemon die?): the tasks after its last line were not run")
    for line in unexpected:
        print("RED", line)
    not_run = sum(len(names & known.get(module, set())) for module, names in failed.items())
    print(f"{'RED' if unexpected else 'OK'}: gradle exit={code}, not run in this sandbox: {not_run} test classes, {time.time() - started:.0f} s, log={log.relative_to(ROOT)}")
    sys.exit(1 if unexpected else 0)


if __name__ == "__main__":
    main()
