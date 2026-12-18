"""Keeps the temp folders of pytest in .local_assets/ of the project."""

from pathlib import Path

import pytest

BASETEMP: Path = Path(__file__).resolve().parents[2] / ".local_assets" / "design" / "pytest"


def pytest_configure(config: pytest.Config) -> None:
    # A --basetemp on the command line has priority.
    if config.option.basetemp:
        return
    BASETEMP.parent.mkdir(parents=True, exist_ok=True)
    config.option.basetemp = str(BASETEMP)
