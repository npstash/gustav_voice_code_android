"""The design tool of the app.

  python -m figma_design import [--check]   read figma/design.fig and write theme/tokens.json; with --check only
                                            compare the result with theme/tokens.json
  python -m figma_design seed SOURCE        write figma/design.fig from SOURCE, an earlier Figma file with the icons
"""

import argparse
import json
import struct
import sys
import zlib
from pathlib import Path

import zstandard

from figma_design.fig_file import FigFileError, read_fig
from figma_design.importer import ImportResult, import_design
from figma_design.kiwi import KiwiError
from figma_design.seed import build
from figma_design.tree import build_tree

ROOT: Path = Path(__file__).resolve().parents[3]
DESIGN: Path = ROOT / "figma" / "design.fig"
TOKENS: Path = ROOT / "theme" / "tokens.json"


def tokens_text(result: ImportResult) -> str:
    return json.dumps(result.tokens, indent=2, ensure_ascii=False) + "\n"


def run_import(design: Path, tokens: Path, check: bool) -> int:
    if not design.is_file():
        print(f"design: the file {design} is missing. Save the design in Figma with Save local copy as this file.", file=sys.stderr)
        return 1
    try:
        result: ImportResult = import_design(document=build_tree(message=read_fig(path=design).message))
    except (FigFileError, KiwiError, ValueError, IndexError, struct.error, zlib.error, zstandard.ZstdError) as error:
        print(f"design: {design} cannot be read: {error}", file=sys.stderr)
        return 1
    for warning in result.warnings:
        print(f"design: warning: {warning}", file=sys.stderr)
    if result.errors:
        print(f"design: {design} lacks {len(result.errors)} part(s) that the app needs:", file=sys.stderr)
        for problem in result.errors:
            print(f"  - {problem}", file=sys.stderr)
        return 1
    text: str = tokens_text(result=result)
    if check:
        if not tokens.is_file() or tokens.read_text(encoding="utf-8") != text:
            print(f"design: {tokens} does not agree with {design}. Run: run.sh design-import", file=sys.stderr)
            return 1
        return 0
    if not tokens.is_file() or tokens.read_text(encoding="utf-8") != text:
        tokens.write_text(text, encoding="utf-8")
        print(f"design: wrote {tokens}")
    return 0


def main(arguments: list[str]) -> int:
    parser: argparse.ArgumentParser = argparse.ArgumentParser(prog="figma_design")
    commands = parser.add_subparsers(dest="command", required=True)
    importing = commands.add_parser("import")
    importing.add_argument("--check", action="store_true")
    importing.add_argument("--design", type=Path, default=DESIGN)
    importing.add_argument("--tokens", type=Path, default=TOKENS)
    seeding = commands.add_parser("seed")
    seeding.add_argument("source", type=Path)
    seeding.add_argument("--target", type=Path, default=DESIGN)
    options: argparse.Namespace = parser.parse_args(arguments)
    if options.command == "import":
        design: object = options.design
        tokens: object = options.tokens
        check: object = options.check
        if not isinstance(design, Path) or not isinstance(tokens, Path) or not isinstance(check, bool):
            raise TypeError("bad arguments")
        return run_import(design=design, tokens=tokens, check=check)
    source: object = options.source
    target: object = options.target
    if not isinstance(source, Path) or not isinstance(target, Path):
        raise TypeError("bad arguments")
    build(source_path=source, target=target)
    print(f"design: wrote {target}")
    return 0


if __name__ == "__main__":
    sys.exit(main(arguments=sys.argv[1:]))
