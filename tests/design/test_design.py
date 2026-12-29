"""Tests of the design tool: the file format, the check of the layers, and the tokens of the design file of the app."""

import json
import shutil
import struct
from pathlib import Path

import pytest

from figma_design.__main__ import run_import
from figma_design import icons
from figma_design.contract import COMPONENT_SETS, COMPONENTS, SCREENS, rules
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
        ("DevicePanel", "the device lists"),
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
        if change.get("name") == "CloseBar":
            change["name"] = "DevicePanel copy"
            break
    copy: Path = tmp_path / "design.fig"
    write_fig(path=copy, fig=fig, file_name="copy")
    result: ImportResult = import_design(document=build_tree(message=read_fig(path=copy).message))
    assert "The component DevicePanel copy is not read by the app." in result.warnings


def test_a_changed_gradient_in_the_design_changes_the_colour_and_the_core_of_a_circle(tmp_path: Path) -> None:
    fig: FigFile = load()
    document: Node = build_tree(message=fig.message)
    page: Node | None = document.child(name="Components")
    assert page is not None
    group: Node | None = page.child(name="RoundButton")
    assert group is not None
    circles: dict[str, Node] = {}
    for button in group.children:
        circle: Node | None = button.child(name="circle")
        assert circle is not None
        circles[button.variant()["circle"]] = circle
    changed: set[tuple[int, int]] = {circles["red"].guid, circles["white"].guid}
    red: dict[str, Value] = {"r": 1.0, "g": 0.0, "b": 0.0, "a": 1.0}
    clear: dict[str, Value] = {**red, "a": 0.0}
    for change in nodes(fig=fig):
        guid: Value | None = change.get("guid")
        if isinstance(guid, dict) and (guid.get("sessionID"), guid.get("localID")) in changed:
            change["fillPaints"] = [{"type": "GRADIENT_RADIAL", "opacity": 1.0, "visible": True, "blendMode": "NORMAL",
                                     "stops": [{"color": red, "position": 0.0}, {"color": red, "position": 0.25},
                                               {"color": clear, "position": 1.0}]}]
    copy: Path = tmp_path / "design.fig"
    write_fig(path=copy, fig=fig, file_name="copy")
    tokens: Path = tmp_path / "tokens.json"
    assert run_import(design=copy, tokens=tokens, check=False) == 0
    written: object = json.loads(tokens.read_text(encoding="utf-8"))
    assert isinstance(written, dict)
    assert written["roundButton"]["red"]["color"]["$value"] == "#FF0000"
    assert written["roundButton"]["core"]["$value"] == 0.25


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


def test_a_required_colour_without_a_solid_fill_gives_an_error(tmp_path: Path) -> None:
    fig: FigFile = _changed(fig=load(), name="color/primary", values={"fillPaints": []})
    assert any("color/primary" in error for error in _errors_of(fig=fig, tmp_path=tmp_path))
    gradient: FigFile = _changed(fig=load(), name="circle",
                                 values={"fillPaints": [{"type": "GRADIENT_LINEAR", "visible": True, "opacity": 1.0}]})
    assert any("GRADIENT_LINEAR" in error for error in _errors_of(fig=gradient, tmp_path=tmp_path))


def test_a_screen_without_the_bar_of_buttons_gives_an_error(tmp_path: Path) -> None:
    fig: FigFile = load()
    fig.message["nodeChanges"] = [
        change for change in nodes(fig=fig)
        if not (change.get("name") == "ButtonBar")
    ]
    assert any("ButtonBar" in error for error in _errors_of(fig=fig, tmp_path=tmp_path))


def test_a_status_line_without_a_line_height_in_px_gives_an_error(tmp_path: Path) -> None:
    fig: FigFile = _changed(fig=load(), name="connection", values={"lineHeight": {"value": 100.0, "units": "PERCENT"}})
    assert any("line height in px" in error for error in _errors_of(fig=fig, tmp_path=tmp_path))


def test_a_flame_baseline_at_the_bottom_gives_an_error(tmp_path: Path) -> None:
    fig: FigFile = _changed(fig=load(), name="flame/baseline",
                            values={"transform": {"m00": 1.0, "m01": 0.0, "m02": 0.0, "m10": 0.0, "m11": 1.0, "m12": 719.0}})
    assert any("flame/baseline" in error for error in _errors_of(fig=fig, tmp_path=tmp_path))


def test_the_design_file_has_only_the_parts_that_the_app_reads() -> None:
    document: Node = build_tree(message=load().message)
    components: Node | None = document.child(name="Components")
    screens: Node | None = document.child(name="Screens")
    assert components is not None and screens is not None
    names: set[str] = {child.name for child in components.children if child.is_component_set or child.type == "SYMBOL"}
    assert {name for name in names if not name.startswith("icon/")} == set(COMPONENT_SETS) | set(COMPONENTS)
    assert {child.name for child in screens.children} == set(SCREENS)


@pytest.mark.parametrize("name", list(icons.ICONS))
def test_the_outline_of_each_icon_becomes_closed_loops(name: str) -> None:
    for outline in icons.loops_of(path=icons.ICONS[name]):
        for curve, next_curve in zip(outline, outline[1:] + outline[:1]):
            assert curve.end == next_curve.start
    network: icons.VectorNetwork = icons.vector_network(name=name)
    vertices, segments, regions = struct.unpack_from("<III", network.blob, 0)
    assert regions == 1
    start: int = 12 + vertices * 12
    ends: list[tuple[int, int]] = []
    for index in range(segments):
        _, first, _, _, last, _, _ = struct.unpack_from("<IIffIff", network.blob, start + index * 28)
        ends.append((first, last))
    place: int = start + segments * 28
    _, loops = struct.unpack_from("<II", network.blob, place)
    place += 8
    assert loops > 0
    for _ in range(loops):
        (count,) = struct.unpack_from("<I", network.blob, place)
        loop: tuple[int, ...] = struct.unpack_from(f"<{count}I", network.blob, place + 4)
        place += 4 + 4 * count
        for segment, following in zip(loop, loop[1:] + loop[:1]):
            assert ends[segment][1] == ends[following][0]
    assert place == len(network.blob)
    assert all(0 <= offset and offset + size <= icons.VIEWPORT for offset, size in zip(network.offset, network.size))


def _guid_of(value: Value | None) -> tuple[Value | None, Value | None]:
    assert isinstance(value, dict)
    return value.get("sessionID"), value.get("localID")


def test_no_instance_has_an_own_size_or_opacity_that_figma_can_drop() -> None:
    changes: list[dict[str, Value]] = nodes(fig=load())
    by_guid: dict[tuple[Value | None, Value | None], dict[str, Value]] = {_guid_of(value=change.get("guid")): change for change in changes}
    instances: list[dict[str, Value]] = [change for change in changes if change.get("type") == "INSTANCE"]
    assert instances
    for instance in instances:
        symbol: Value | None = instance.get("symbolData")
        assert isinstance(symbol, dict)
        component: dict[str, Value] = by_guid[_guid_of(value=symbol.get("symbolID"))]
        assert instance.get("opacity", 1.0) == 1.0, instance.get("name")
        # The auto layout gives the size of an instance that fills its parent.
        if "stackChildPrimaryGrow" not in instance and instance.get("stackChildAlignSelf") != "STRETCH":
            assert instance.get("size") == component.get("size"), instance.get("name")


def test_a_path_with_an_arc_gives_an_error() -> None:
    with pytest.raises(ValueError, match="unknown command"):
        icons.loops_of(path="M0 0A2 2 0 0 1 4 4Z")


def test_a_smooth_curve_after_a_line_starts_without_a_bend() -> None:
    curve: icons.Segment = icons.loops_of(path="M0 0C0 1 1 2 2 2L4 2S6 3 6 4Z")[0][2]
    assert curve.first == curve.start


@pytest.mark.parametrize("position", [0.0, 1.0])
def test_a_circle_without_an_opaque_middle_and_a_soft_edge_gives_an_error(position: float, tmp_path: Path) -> None:
    color: dict[str, Value] = {"r": 1.0, "g": 0.0, "b": 0.0, "a": 1.0}
    paint: dict[str, Value] = {"type": "GRADIENT_RADIAL", "opacity": 1.0, "visible": True, "stops": [{"color": color, "position": position}]}
    errors: list[str] = _errors_of(fig=_changed(fig=load(), name="circle", values={"fillPaints": [paint]}), tmp_path=tmp_path)
    assert any("a colour that ends between the middle and the edge" in error for error in errors), errors


def test_a_car_screen_without_a_height_gives_an_error(tmp_path: Path) -> None:
    fig: FigFile = _changed(fig=load(), name="screen/ConversationCar", values={"size": {"x": 800.0, "y": 0.0}})
    assert any("a height of more than 0" in error for error in _errors_of(fig=fig, tmp_path=tmp_path))
