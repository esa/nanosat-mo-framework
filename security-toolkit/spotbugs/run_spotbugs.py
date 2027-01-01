#!/usr/bin/env python3
"""Checks the compiled code of the NMF with the security rules of SpotBugs and Find Security Bugs.

The result is target/spotbugs.sarif, in the format that GitHub shows under "Code scanning".
Warnings do not make this script fail; only a problem of the check itself does.
See the README of the security toolkit for the commands that must run before.
"""
import json
import os
import subprocess
import sys
from pathlib import Path
from urllib.parse import unquote, urlparse

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
TARGET = HERE / "target"
REPORT = TARGET / "spotbugs.sarif"
# These hold test code, and programs that attack the NMF on purpose
SKIPPED = {"target", "testbeds", "security-toolkit", ".git"}


def find_modules():
    """Returns the folders of the modules with Java code. The generated APIs have none in src/."""
    modules = []
    for folder, subfolders, _ in os.walk(ROOT):
        subfolders[:] = [name for name in subfolders if name not in SKIPPED]
        if (Path(folder) / "src/main/java").is_dir():
            modules.append(Path(folder))
    return sorted(modules)


def read_class_path(modules):
    """Returns the JARs that the modules use, which SpotBugs needs to understand the code."""
    jars = set()
    for module in modules:
        jars.update((module / "target/spotbugs-classpath.txt").read_text().strip().split(os.pathsep))
    return sorted(jars - {""})


def correct_paths(run):
    """Makes the file names relative to the repository; SpotBugs gives the source folder separately."""
    bases = run.pop("originalUriBaseIds", {})
    for result in run["results"]:
        for location in result["locations"]:
            file = location["physicalLocation"]["artifactLocation"]
            folder = unquote(urlparse(bases[file.pop("uriBaseId")]["uri"]).path)
            path = Path(folder) / file["uri"]
            if not path.is_file():
                sys.exit("The source file of a warning was not found: " + str(path))
            file["uri"] = path.relative_to(ROOT).as_posix()


def main():
    modules = find_modules()
    not_built = [str(m.relative_to(ROOT)) for m in modules
                 if not (m / "target/classes").is_dir() or not (m / "target/spotbugs-classpath.txt").is_file()]
    if not modules or not_built:
        sys.exit("Not built, or without a class path file: " + ", ".join(not_built))

    REPORT.unlink(missing_ok=True)
    plugin = next((TARGET / "lib").glob("findsecbugs-plugin-*.jar"))
    subprocess.run(
        ["java", "-Xmx4g", "-cp", str(TARGET / "lib" / "*"), "edu.umd.cs.findbugs.FindBugs2",
         "-quiet", "-medium", "-pluginList", str(plugin), "-include", str(HERE / "filter.xml"),
         "-sourcepath", os.pathsep.join(str(m / "src/main/java") for m in modules),
         "-auxclasspath", os.pathsep.join(read_class_path(modules)),
         "-sarif=" + str(REPORT)] + [str(m / "target/classes") for m in modules],
        check=True)

    report = json.loads(REPORT.read_text())
    run = report["runs"][0]
    if not run["invocations"][0]["executionSuccessful"]:
        sys.exit("SpotBugs did not finish")
    correct_paths(run)
    REPORT.write_text(json.dumps(report))
    print("Checked modules: {}, warnings: {}, report: {}".format(len(modules), len(run["results"]), REPORT))


if __name__ == "__main__":
    main()
