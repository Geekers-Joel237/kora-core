import glob
import html
import os
import sys
import xml.etree.ElementTree as ElementTree

MESSAGE_LIMIT = 300


def first_line(text):
    line = (text or "").strip().splitlines()[0] if (text or "").strip() else ""
    return line if len(line) <= MESSAGE_LIMIT else line[:MESSAGE_LIMIT] + "…"


def cell(text):
    return html.escape(text).replace("|", "\\|")


def main(results_glob):
    tests = failures = skipped = 0
    seconds = 0.0
    failed = []
    for report in sorted(glob.glob(results_glob, recursive=True)):
        suite = ElementTree.parse(report).getroot()
        for case in suite.iter("testcase"):
            tests += 1
            seconds += float(case.get("time") or 0)
            if case.find("skipped") is not None:
                skipped += 1
            problem = case.find("failure")
            if problem is None:
                problem = case.find("error")
            if problem is not None:
                failures += 1
                failed.append((case.get("classname", ""), case.get("name", ""),
                               first_line(problem.get("message") or problem.text)))

    lines = ["## Tests", ""]
    if tests == 0:
        lines.append("No test report found: the build stopped before the tests ran.")
    else:
        verdict = "❌" if failures else "✅"
        lines.append(f"{verdict} **{tests - failures - skipped} passed**, **{failures} failed**, "
                     f"{skipped} skipped, {seconds:.0f} s of test time.")
    if failed:
        lines += ["", "| Class | Test | Message |", "|---|---|---|"]
        for classname, name, message in failed:
            lines.append(f"| `{cell(classname.rsplit('.', 1)[-1])}` | `{cell(name)}` | {cell(message)} |")

    with open(os.environ.get("GITHUB_STEP_SUMMARY", "/dev/stdout"), "a", encoding="utf-8") as summary:
        summary.write("\n".join(lines) + "\n")


def results_of_the_widest_run():
    for task in ("test", "unitTest"):
        if glob.glob(f"build/test-results/{task}/*.xml"):
            return f"build/test-results/{task}/*.xml"
    return "build/test-results/test/*.xml"


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else results_of_the_widest_run())
