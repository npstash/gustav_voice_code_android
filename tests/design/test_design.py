"""Tests of the design tool: the file format, the check of the layers, and the tokens of the design file of the app."""

import json
import shutil
from pathlib import Path

import pytest

from figma_design.__main__ import run_import
from figma_design.contract import COMPONENT_SETS, rules
from figma_design.fig_file import FigFile, read_fig, write_fig
from figma_design.importer import ImportResult, import_design
from figma_design.kiwi import Value, encode
from figma_design.tree import Node, build_tree

ROOT: Path = Path(__file__).resolve().parents[2]
DESIGN: Path = ROOT / "figma" / "design.fig"


def load() -> FigFile:
    return read_fig(path=DESIGN)


def nodes(fig: FigFile) -> list[dict[str, Value]]:
    changes: Value | None = fig.message.get("nodeChanges")
    assert isinstance(changes, list)
    return [change for change in changes if isinstance(change, dict)]


def test_the_content_of_a_file_is_the_same_after_a_decode_and_an_encode() -> None:
    fig: FigFile = load()
    again: bytes = encode(definitions=fig.schema, message=fig.message, root="Message")
    copy: Path = ROOT / ".local_assets" / "design" / "copy.fig"
    copy.parent.mkdir(parents=True, exist_ok=True)
    write_fig(path=copy, fig=fig, file_name="copy")
    assert encode(definitions=fig.schema, message=read_fig(path=copy).message, root="Message") == again


def test_the_design_file_of_the_app_has_each_part_and_no_unknown_part() -> None:
    result: ImportResult = import_design(document=build_tree(message=load().message))
    assert result.errors == []
    assert result.warnings == []
    assert len(rules()) > 100


def test_the_tokens_file_agrees_with_the_design_file() -> None:
    assert run_import(design=DESIGN, tokens=ROOT / "theme" / "tokens.json", check=True) == 0


def test_each_variant_of_each_component_set_is_in_the_design_file() -> None:
    document: Node = build_tree(message=load().message)
    page: Node | None = document.child(name="Components")
    assert page is not None
    for name, variants in COMPONENT_SETS.items():
        group: Node | None = page.child(name=name)
        assert group is not None and group.is_component_set, name
        assert sorted(map(str, (child.variant() for child in group.children))) == sorted(map(str, variants)), name


def _without(fig: FigFile, name: str) -> FigFile:
    removed: set[tuple[int, int]] = set()
    changes: list[dict[str, Value]] = nodes(fig=fig)
    for change in changes:
        guid: Value | None = change.get("guid")
        if change.get("name") == name and isinstance(guid, dict):
            session, local = guid.get("sessionID"), guid.get("localID")
            assert isinstance(session, int) and isinstance(local, int)
            removed.add((session, local))
    assert removed, name
    fig.message["nodeChanges"] = [change for change in changes if change.get("name") != name]
    return fig


@pytest.mark.parametrize(
    ("layer", "expected"),
    [
        ("slot/background", "the area of the animated background"),
        ("kind=reply", "the variant Bubble[kind=reply]"),
        ("color/primary", "the theme colour primary"),
    ],
)
def test_a_missing_layer_gives_an_error_that_names_it_and_its_use(layer: str, expected: str, tmp_path: Path) -> None:
    broken: Path = tmp_path / "design.fig"
    write_fig(path=broken, fig=_without(fig=load(), name=layer), file_name="broken")
    result: ImportResult = import_design(document=build_tree(message=read_fig(path=broken).message))
    assert any(expected in error for error in result.errors), result.errors
    tokens: Path = tmp_path / "tokens.json"
    assert run_import(design=broken, tokens=tokens, check=False) == 1
    assert not tokens.exists()


def test_an_unknown_component_gives_a_warning_and_no_error(tmp_path: Path) -> None:
    fig: FigFile = load()
    for change in nodes(fig=fig):
        if change.get("name") == "CommandField":
            change["name"] = "CommandField copy"
            break
    copy: Path = tmp_path / "design.fig"
    write_fig(path=copy, fig=fig, file_name="copy")
    result: ImportResult = import_design(document=build_tree(message=read_fig(path=copy).message))
    assert "The component CommandField copy is not read by the app." in result.warnings


def test_a_changed_fill_in_the_design_changes_its_token(tmp_path: Path) -> None:
    fig: FigFile = load()
    for change in nodes(fig=fig):
        if change.get("name") == "kind=mic, state=active":
            change["fillPaints"] = [{"type": "SOLID", "color": {"r": 1.0, "g": 0.0, "b": 0.0, "a": 1.0}, "opacity": 1.0,
                                     "visible": True, "blendMode": "NORMAL"}]
    copy: Path = tmp_path / "design.fig"
    write_fig(path=copy, fig=fig, file_name="copy")
    tokens: Path = tmp_path / "tokens.json"
    assert run_import(design=copy, tokens=tokens, check=False) == 0
    written: object = json.loads(tokens.read_text(encoding="utf-8"))
    assert isinstance(written, dict)
    assert written["controlButton"]["mic"]["active"]["fill"]["$value"] == "#FF0000"


def test_a_file_that_is_not_a_figma_file_gives_an_error(tmp_path: Path) -> None:
    other: Path = tmp_path / "design.fig"
    shutil.copy(ROOT / "theme" / "tokens.json", other)
    assert run_import(design=other, tokens=tmp_path / "tokens.json", check=False) == 1


def _changed(fig: FigFile, name: str, values: dict[str, Value], drop: tuple[str, ...] = ()) -> FigFile:
    found: bool = False
    for change in nodes(fig=fig):
        if change.get("name") == name:
            change.update(values)
            for key in drop:
                change.pop(key, None)
            found = True
    assert found, name
    return fig


def _errors_of(fig: FigFile, tmp_path: Path) -> list[str]:
    copy: Path = tmp_path / "design.fig"
    write_fig(path=copy, fig=fig, file_name="copy")
    return import_design(document=build_tree(message=read_fig(path=copy).message)).errors


def test_a_hugging_row_without_its_default_sizing_still_hugs(tmp_path: Path) -> None:
    fig: FigFile = _changed(fig=load(), name="kind=spoken", values={}, drop=("stackPrimarySizing", "stackCounterSizing"))
    copy: Path = tmp_path / "design.fig"
    write_fig(path=copy, fig=fig, file_name="copy")
    result: ImportResult = import_design(document=build_tree(message=read_fig(path=copy).message))
    assert result.errors == []
    bubble: Value | None = result.tokens.get("bubble")
    assert isinstance(bubble, dict)
    spoken: Value | None = bubble.get("spoken")
    assert isinstance(spoken, dict)
    assert spoken["hugWidth"] == {"$type": "boolean", "$value": True}


def test_a_background_slot_outside_the_screen_gives_an_error(tmp_path: Path) -> None:
    fig: FigFile = _changed(fig=load(), name="slot/background",
                            values={"transform": {"m00": 1.0, "m01": 0.0, "m02": -4.0, "m10": 0.0, "m11": 1.0, "m12": 0.0}})
    assert any("inside screen/Conversation" in error for error in _errors_of(fig=fig, tmp_path=tmp_path))


def test_a_required_colour_without_a_solid_fill_gives_an_error(tmp_path: Path) -> None:
    fig: FigFile = _changed(fig=load(), name="color/primary", values={"fillPaints": []})
    assert any("color/primary" in error for error in _errors_of(fig=fig, tmp_path=tmp_path))
    gradient: FigFile = _changed(fig=load(), name="kind=mic, state=active",
                                 values={"fillPaints": [{"type": "GRADIENT_LINEAR", "visible": True, "opacity": 1.0}]})
    assert any("GRADIENT_LINEAR" in error for error in _errors_of(fig=gradient, tmp_path=tmp_path))


def test_a_screen_without_the_bar_gives_an_error(tmp_path: Path) -> None:
    fig: FigFile = load()
    fig.message["nodeChanges"] = [
        change for change in nodes(fig=fig)
        if not (change.get("name") == "NavBar" and change.get("type") == "INSTANCE")
    ]
    assert any("NavBar" in error for error in _errors_of(fig=fig, tmp_path=tmp_path))


def test_a_status_line_without_a_line_height_in_px_gives_an_error(tmp_path: Path) -> None:
    fig: FigFile = _changed(fig=load(), name="agent", values={"lineHeight": {"value": 100.0, "units": "PERCENT"}})
    assert any("line height in px" in error for error in _errors_of(fig=fig, tmp_path=tmp_path))


def test_a_flame_baseline_at_the_bottom_gives_an_error(tmp_path: Path) -> None:
    fig: FigFile = _changed(fig=load(), name="flame/baseline",
                            values={"transform": {"m00": 1.0, "m01": 0.0, "m02": 0.0, "m10": 0.0, "m11": 1.0, "m12": 719.0}})
    assert any("flame/baseline" in error for error in _errors_of(fig=fig, tmp_path=tmp_path))


def test_the_landscape_frame_gives_the_widths_of_its_columns_and_the_area_of_the_background() -> None:
    result: ImportResult = import_design(document=build_tree(message=load().message))
    screen: Value | None = result.tokens.get("screen")
    assert isinstance(screen, dict)
    landscape: Value | None = screen.get("landscape")
    rail: Value | None = result.tokens.get("navRail")
    assert isinstance(landscape, dict) and isinstance(rail, dict)
    devices: Value | None = landscape.get("deviceColumn")
    background: Value | None = landscape.get("background")
    assert isinstance(devices, dict) and isinstance(background, dict)
    assert rail["width"] == {"$type": "dimension", "$value": "88px"}
    assert devices["width"] == {"$type": "dimension", "$value": "160px"}
    # The background starts at the right side of the bar of the views and reaches the bottom edge of the screen.
    assert background["start"] == rail["width"]
    assert background["bottom"] == {"$type": "dimension", "$value": "0px"}


def test_a_landscape_background_slot_below_the_screen_gives_an_error(tmp_path: Path) -> None:
    fig: FigFile = load()
    document: Node = build_tree(message=fig.message)
    screens: Node | None = document.child(name="Screens")
    landscape: Node | None = screens.child(name="screen/ConversationLandscape") if screens is not None else None
    slot: Node | None = landscape.child(name="slot/background") if landscape is not None else None
    assert slot is not None
    for change in nodes(fig=fig):
        guid: Value | None = change.get("guid")
        if isinstance(guid, dict) and (guid.get("sessionID"), guid.get("localID")) == slot.guid:
            change["transform"] = {"m00": 1.0, "m01": 0.0, "m02": 88.0, "m10": 0.0, "m11": 1.0, "m12": 8.0}
    assert any("inside screen/ConversationLandscape and inside its edges" in error for error in _errors_of(fig=fig, tmp_path=tmp_path))
