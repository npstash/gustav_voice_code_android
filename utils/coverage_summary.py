"""Makes one report of the line coverage of all test runs of the project.

It reads the report of the JVM tests (the XML file of Kover) and the report of the tests of the design tool (the JSON
file of coverage.py). The two runs cover different files: the union is the sum of their lines.
It writes one line for the project, for each top folder and for each file.
"""

import argparse
import json
import sys
import xml.etree.ElementTree as ElementTree
from dataclasses import dataclass
from pathlib import Path


@dataclass(frozen=True)
class Lines:
    """The lines of one scope that the tests can run, and the lines that they ran."""

    covered: int
    total: int

    def plus(self, other: "Lines") -> "Lines":
        return Lines(covered=self.covered + other.covered, total=self.total + other.total)

    def percent(self) -> str:
        if self.total == 0:
            return "no lines"
        return f"{round(100 * self.covered / self.total)} %"


def source_path(root: Path, package: str, name: str) -> str:
    """Gives the path of a Kotlin file in the repository.

    A file that one module has in more than one source set gets `*` for the source set: the report does not tell
    which one the build used. A file that the build makes has no path in the repository.
    """
    found: list[Path] = sorted(root.glob(f"*/src/*/kotlin/{package}/{name}"))
    modules: set[str] = {path.relative_to(root).parts[0] for path in found}
    if len(found) == 1:
        return found[0].relative_to(root).as_posix()
    if len(modules) == 1:
        return f"{modules.pop()}/src/*/kotlin/{package}/{name}"
    return f"generated/{package}/{name}"


def jvm_lines(root: Path, report: Path) -> dict[str, Lines]:
    """Reads the lines of each source file from the XML report of Kover."""
    files: dict[str, Lines] = {}
    for package in ElementTree.parse(source=report).getroot().iter(tag="package"):
        for source in package.iter(tag="sourcefile"):
            for counter in source.findall(path="counter"):
                if counter.get(key="type") == "LINE":
                    covered: int = int(counter.get(key="covered", default="0"))
                    missed: int = int(counter.get(key="missed", default="0"))
                    path: str = source_path(
                        root=root, package=package.get(key="name", default=""), name=source.get(key="name", default="")
                    )
                    # Two files of the build can get the same path: their lines add up.
                    files[path] = files.get(path, Lines(covered=0, total=0)).plus(
                        other=Lines(covered=covered, total=covered + missed)
                    )
    return files


def python_lines(root: Path, report: Path) -> dict[str, Lines]:
    """Reads the lines of each source file from the JSON report of coverage.py."""
    files: dict[str, Lines] = {}
    data: object = json.loads(report.read_text(encoding="utf-8"))
    if not isinstance(data, dict) or not isinstance(data.get("files"), dict):
        raise ValueError(f"{report} is not a report of coverage.py")
    for name, entry in data["files"].items():
        summary: object = entry.get("summary") if isinstance(entry, dict) else None
        if not isinstance(name, str) or not isinstance(summary, dict):
            raise ValueError(f"{report} has a file without a summary")
        path: Path = Path(name)
        if path.is_absolute():
            path = path.relative_to(root)
        files[path.as_posix()] = Lines(covered=int(summary["covered_lines"]), total=int(summary["num_statements"]))
    return files


def summary_rows(files: dict[str, Lines]) -> list[tuple[str, Lines]]:
    """Gives the rows of the report: the project, each top folder, then each file."""
    project: Lines = Lines(covered=0, total=0)
    folders: dict[str, Lines] = {}
    for path, lines in files.items():
        folder: str = path.split("/")[0] + "/"
        project = project.plus(other=lines)
        folders[folder] = folders.get(folder, Lines(covered=0, total=0)).plus(other=lines)
    rows: list[tuple[str, Lines]] = [("Project", project)]
    rows += sorted(folders.items())
    rows += sorted(files.items())
    return rows


@dataclass(frozen=True)
class Arguments:
    root: Path
    jvm: Path
    python: Path
    output: Path


def parse_arguments() -> Arguments:
    parser: argparse.ArgumentParser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True, help="the root of the repository")
    parser.add_argument("--jvm", type=Path, required=True, help="the XML report of Kover")
    parser.add_argument("--python", type=Path, required=True, help="the JSON report of coverage.py")
    parser.add_argument("--output", type=Path, required=True, help="the file of the report")
    values: argparse.Namespace = parser.parse_args()
    return Arguments(root=values.root.resolve(), jvm=values.jvm, python=values.python, output=values.output)


def main() -> int:
    arguments: Arguments = parse_arguments()
    files: dict[str, Lines] = jvm_lines(root=arguments.root, report=arguments.jvm)
    files.update(python_lines(root=arguments.root, report=arguments.python))
    rows: list[tuple[str, Lines]] = summary_rows(files=files)
    text: str = "".join(f"{scope}\t{lines.percent()}\t{lines.covered}/{lines.total}\n" for scope, lines in rows)
    arguments.output.write_text(data=text, encoding="utf-8")
    print(f"Line coverage of all test runs: {rows[0][1].percent()}. The report is {arguments.output}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
