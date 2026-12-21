"""Writes the first editable design file: the pages Tokens, Components and Screens with the named layers of the app.

The icons come from an earlier Figma file of the app. The other layers are made here, in dp.
"""

import copy
from dataclasses import dataclass, field
from enum import Enum
from pathlib import Path

from figma_design.fig_file import FigFile, read_fig, write_fig
from figma_design.kiwi import Value
from figma_design.tree import Axis, Node, build_tree

SESSION: int = 100
FONT_FAMILY: str = "Roboto"


class Kind(Enum):
    FRAME = "FRAME"
    COMPONENT = "SYMBOL"
    COMPONENT_SET = "SET"
    TEXT = "TEXT"
    INSTANCE = "INSTANCE"
    ICON = "ICON"
    RECTANGLE = "RECTANGLE"
    PAGE = "CANVAS"


class Align(Enum):
    START = "MIN"
    CENTER = "CENTER"
    END = "MAX"


@dataclass
class Box:
    name: str
    kind: Kind = Kind.FRAME
    width: float | None = None
    height: float | None = None
    axis: Axis | None = None
    gap: float = 0.0
    padding: tuple[float, float, float, float] = (0.0, 0.0, 0.0, 0.0)
    fill: str | None = None
    stroke: str | None = None
    stroke_width: float = 0.0
    radius: float = 0.0
    opacity: float = 1.0
    children: list["Box"] = field(default_factory=list)
    text: str = ""
    font_size: float = 14.0
    font_style: str = "Regular"
    line_height: float | None = None
    grow: bool = False
    stretch: bool = False
    align_self: Align | None = None
    primary_align: Align = Align.START
    counter_align: Align = Align.START
    position: tuple[float, float] | None = None
    max_width: float | None = None
    icon: str = ""
    instance_of: "Box | None" = None
    # Filled by the layout.
    x: float = 0.0
    y: float = 0.0
    w: float = 0.0
    h: float = 0.0
    guid: tuple[int, int] = (0, 0)


def text(name: str, content: str, size: float, color: str, style: str = "Regular", line_height: float | None = None,
         stretch: bool = False) -> Box:
    return Box(name=name, kind=Kind.TEXT, text=content, font_size=size, font_style=style, fill=color,
               line_height=line_height, stretch=stretch)


def icon(name: str, source: str, size: float, color: str) -> Box:
    return Box(name=name, kind=Kind.ICON, icon=source, width=size, height=size, fill=color)


def instance(name: str, of: Box, grow: bool = False, stretch: bool = False, align_self: Align | None = None,
             width: float | None = None, height: float | None = None) -> Box:
    return Box(name=name, kind=Kind.INSTANCE, instance_of=of, grow=grow, stretch=stretch, align_self=align_self,
               width=width, height=height)


# Layout ---------------------------------------------------------------------------------------------------------

def _text_size(box: Box) -> tuple[float, float]:
    line: float = box.line_height or round(box.font_size * 4 / 3)
    lines: list[str] = box.text.split("\n")
    weight: float = 0.56 if box.font_style in ("Medium", "SemiBold", "Bold") else 0.53
    return max(len(item) for item in lines) * box.font_size * weight, line * len(lines)


def measure(box: Box) -> tuple[float, float]:
    """The natural size: a fixed size, else the size of the content."""
    if box.kind == Kind.TEXT:
        width, height = _text_size(box=box)
        return box.width or width, box.height or height
    if box.kind == Kind.INSTANCE and box.instance_of is not None:
        width, height = measure(box=box.instance_of)
        return box.width or width, box.height or height
    if box.kind in (Kind.ICON, Kind.RECTANGLE) or box.axis is None:
        width = box.width or 0.0
        height = box.height or 0.0
        if box.axis is None and box.children:
            for child in box.children:
                child_width, child_height = measure(box=child)
                px, py = child.position or (0.0, 0.0)
                width = max(width, px + child_width + box.padding[2])
                height = max(height, py + child_height + box.padding[3])
        return width, height
    flow: list[Box] = [child for child in box.children if child.position is None]
    sizes: list[tuple[float, float]] = [measure(box=child) for child in flow]
    start, top, end, bottom = box.padding
    gaps: float = box.gap * max(len(flow) - 1, 0)
    if box.axis == Axis.ROW:
        width = sum(size[0] for size in sizes) + gaps + start + end
        height = max((size[1] for size in sizes), default=0.0) + top + bottom
    else:
        width = max((size[0] for size in sizes), default=0.0) + start + end
        height = sum(size[1] for size in sizes) + gaps + top + bottom
    if box.max_width is not None:
        width = min(width, box.max_width)
    return box.width or width, box.height or height


def place(box: Box, x: float, y: float, width: float, height: float) -> None:
    box.x, box.y, box.w, box.h = x, y, width, height
    if box.kind in (Kind.INSTANCE, Kind.TEXT, Kind.ICON, Kind.RECTANGLE):
        return
    start, top, end, bottom = box.padding
    for child in box.children:
        if child.position is not None or box.axis is None:
            child_width, child_height = measure(box=child)
            px, py = child.position or (0.0, 0.0)
            place(box=child, x=px, y=py, width=child_width, height=child_height)
    if box.axis is None:
        return
    flow: list[Box] = [child for child in box.children if child.position is None]
    row: bool = box.axis == Axis.ROW
    inner_main: float = (width - start - end) if row else (height - top - bottom)
    inner_cross: float = (height - top - bottom) if row else (width - start - end)
    sizes: list[list[float]] = []
    for child in flow:
        child_width, child_height = measure(box=child)
        main, cross = (child_width, child_height) if row else (child_height, child_width)
        if child.stretch:
            cross = inner_cross
        sizes.append([main, min(cross, inner_cross) if not child.stretch else cross])
    growing: list[int] = [index for index, child in enumerate(flow) if child.grow]
    used: float = sum(size[0] for size in sizes) + box.gap * max(len(flow) - 1, 0)
    if growing:
        share: float = (inner_main - used + sum(sizes[index][0] for index in growing)) / len(growing)
        for index in growing:
            sizes[index][0] = max(share, 0.0)
        used = inner_main
    cursor: float = start if row else top
    if not growing and box.primary_align == Align.CENTER:
        cursor += (inner_main - used) / 2
    elif not growing and box.primary_align == Align.END:
        cursor += inner_main - used
    for child, (main, cross) in zip(flow, sizes):
        align: Align = child.align_self or box.counter_align
        offset: float = 0.0
        if align == Align.CENTER:
            offset = (inner_cross - cross) / 2
        elif align == Align.END:
            offset = inner_cross - cross
        if row:
            place(box=child, x=cursor, y=top + offset, width=main, height=cross)
        else:
            place(box=child, x=start + offset, y=cursor, width=cross, height=main)
        cursor += main + box.gap


# Nodes ----------------------------------------------------------------------------------------------------------

def _paint(color: str) -> dict[str, Value]:
    red, green, blue = (int(color[index:index + 2], 16) / 255 for index in (1, 3, 5))
    alpha: float = int(color[7:9], 16) / 255 if len(color) == 9 else 1.0
    return {
        "type": "SOLID",
        "color": {"r": red, "g": green, "b": blue, "a": 1.0},
        "opacity": alpha,
        "visible": True,
        "blendMode": "NORMAL",
    }


def _position_key(index: int) -> str:
    # The order of the siblings: Figma sorts these keys as text.
    return chr(34 + index // 90) + chr(34 + index % 90)


class Emitter:
    def __init__(self, icons: dict[str, Node]) -> None:
        self.next_id: int = 1
        self.nodes: list[dict[str, Value]] = []
        self.icons: dict[str, Node] = icons

    def new_guid(self) -> tuple[int, int]:
        self.next_id += 1
        return SESSION, self.next_id

    def assign(self, box: Box) -> None:
        """Gives each box its id before the nodes are written, so that an instance can point to a later component."""
        box.guid = self.new_guid()
        if box.kind != Kind.INSTANCE:
            for child in box.children:
                self.assign(box=child)

    def emit(self, box: Box, parent: tuple[int, int], index: int, parent_box: Box | None) -> None:
        node: dict[str, Value] = {
            "guid": {"sessionID": box.guid[0], "localID": box.guid[1]},
            "phase": "CREATED",
            "parentIndex": {"guid": {"sessionID": parent[0], "localID": parent[1]}, "position": _position_key(index=index)},
            "name": box.name,
            "visible": True,
            "opacity": box.opacity,
        }
        if box.kind == Kind.PAGE:
            node["type"] = "CANVAS"
            node["backgroundColor"] = {"r": 0.118, "g": 0.118, "b": 0.118, "a": 1.0}
            node["backgroundEnabled"] = True
            self.nodes.append(node)
            for position, child in enumerate(box.children):
                self.emit(box=child, parent=box.guid, index=position, parent_box=box)
            return
        node["size"] = {"x": box.w, "y": box.h}
        node["transform"] = {"m00": 1.0, "m01": 0.0, "m02": box.x, "m10": 0.0, "m11": 1.0, "m12": box.y}
        if parent_box is not None and parent_box.axis is not None:
            if box.position is not None:
                node["stackPositioning"] = "ABSOLUTE"
            if box.grow:
                node["stackChildPrimaryGrow"] = 1.0
            if box.stretch:
                node["stackChildAlignSelf"] = "STRETCH"
            elif box.align_self is not None:
                node["stackChildAlignSelf"] = box.align_self.value
        if box.kind == Kind.TEXT:
            self._text(node=node, box=box, parent_box=parent_box)
            return
        if box.kind == Kind.ICON:
            self._icon(node=node, box=box)
            return
        if box.kind == Kind.INSTANCE:
            target: Box | None = box.instance_of
            if target is None:
                raise ValueError(f"the instance {box.name} has no component")
            node["type"] = "INSTANCE"
            node["symbolData"] = {
                "symbolID": {"sessionID": target.guid[0], "localID": target.guid[1]},
                "symbolOverrides": [],
                "uniformScaleFactor": 1.0,
            }
            self.nodes.append(node)
            return
        node["type"] = {Kind.COMPONENT: "SYMBOL", Kind.RECTANGLE: "ROUNDED_RECTANGLE"}.get(box.kind, "FRAME")
        if box.kind == Kind.COMPONENT_SET:
            node["isStateGroup"] = True
            box.stroke = box.stroke or "#9747FF"
            box.stroke_width = box.stroke_width or 1.0
            box.radius = box.radius or 5.0
        node["fillPaints"] = [_paint(color=box.fill)] if box.fill else []
        if box.stroke:
            node["strokePaints"] = [_paint(color=box.stroke)]
            node["strokeWeight"] = box.stroke_width
            node["strokeAlign"] = "INSIDE"
        if box.radius:
            node["cornerRadius"] = box.radius
            for corner in ("TopLeft", "TopRight", "BottomLeft", "BottomRight"):
                node[f"rectangle{corner}CornerRadius"] = box.radius
        if box.kind != Kind.RECTANGLE:
            node["frameMaskDisabled"] = True
        if box.max_width is not None:
            node["maxSize"] = {"value": {"x": box.max_width, "y": 100000.0}}
        if box.axis is not None:
            start, top, end, bottom = box.padding
            node["stackMode"] = "HORIZONTAL" if box.axis == Axis.ROW else "VERTICAL"
            node["stackSpacing"] = box.gap
            node["stackHorizontalPadding"] = start
            node["stackVerticalPadding"] = top
            node["stackPaddingRight"] = end
            node["stackPaddingBottom"] = bottom
            fixed_width: bool = box.width is not None
            fixed_height: bool = box.height is not None
            primary_fixed, counter_fixed = (fixed_width, fixed_height) if box.axis == Axis.ROW else (fixed_height, fixed_width)
            node["stackPrimarySizing"] = "FIXED" if primary_fixed else "RESIZE_TO_FIT_WITH_IMPLICIT_SIZE"
            node["stackCounterSizing"] = "FIXED" if counter_fixed else "RESIZE_TO_FIT_WITH_IMPLICIT_SIZE"
            node["stackPrimaryAlignItems"] = box.primary_align.value
            node["stackCounterAlignItems"] = box.counter_align.value
        self.nodes.append(node)
        for position, child in enumerate(box.children):
            self.emit(box=child, parent=box.guid, index=position, parent_box=box)

    def _text(self, node: dict[str, Value], box: Box, parent_box: Box | None) -> None:
        italic: bool = box.font_style.endswith("Italic")
        node.update({
            "type": "TEXT",
            "fontSize": box.font_size,
            "fontName": {"family": FONT_FAMILY, "style": box.font_style, "postscript": ""},
            "textData": {"characters": box.text},
            "lineHeight": {"value": box.line_height or round(box.font_size * 4 / 3), "units": "PIXELS"},
            "letterSpacing": {"value": 0.0, "units": "PERCENT"},
            "textAlignVertical": "CENTER" if box.height else "TOP",
            "textAutoResize": "HEIGHT" if box.stretch or box.width else "WIDTH_AND_HEIGHT",
            "fillPaints": [_paint(color=box.fill or "#FFFFFF")],
        })
        if italic:
            node["fontName"] = {"family": FONT_FAMILY, "style": box.font_style, "postscript": ""}
        self.nodes.append(node)

    def _icon(self, node: dict[str, Value], box: Box) -> None:
        source: Node = self.icons[box.icon]
        scale: float = box.w / max(source.size[0], 0.001)
        node.update({"type": "FRAME", "fillPaints": [], "frameMaskDisabled": False})
        self.nodes.append(node)
        self._copy_children(source=source, parent=box.guid, scale=scale, color=box.fill or "#FFFFFF")

    def _copy_children(self, source: Node, parent: tuple[int, int], scale: float, color: str) -> None:
        for position, child in enumerate(source.children):
            raw: dict[str, Value] = copy.deepcopy(child.raw)
            guid: tuple[int, int] = self.new_guid()
            raw["guid"] = {"sessionID": guid[0], "localID": guid[1]}
            raw["parentIndex"] = {"guid": {"sessionID": parent[0], "localID": parent[1]}, "position": _position_key(index=position)}
            for derived in ("fillGeometry", "strokeGeometry", "editInfo"):
                raw.pop(derived, None)
            width, height = child.size
            raw["size"] = {"x": width * scale, "y": height * scale}
            x, y = child.offset
            raw["transform"] = {"m00": 1.0, "m01": 0.0, "m02": x * scale, "m10": 0.0, "m11": 1.0, "m12": y * scale}
            weight: Value | None = raw.get("strokeWeight")
            if isinstance(weight, (int, float)):
                raw["strokeWeight"] = float(weight) * scale
            for key in ("fillPaints", "strokePaints"):
                paints: Value | None = raw.get(key)
                if isinstance(paints, list) and child.type != "FRAME":
                    raw[key] = [_paint(color=color) if isinstance(paint, dict) and paint.get("visible") is not False else paint
                                for paint in paints]
            self.nodes.append(raw)
            self._copy_children(source=child, parent=guid, scale=scale, color=color)


# The design -----------------------------------------------------------------------------------------------------

WHITE: str = "#FFFFFF"
OUTLINE: str = "#73818E"
OUTLINE_SOFT: str = "#73818E4D"
PANEL: str = "#2A31384D"
TEXT_MAIN: str = "#E2E6EA"
TEXT_SOFT: str = "#BCC5CE"
STATUS_TEXT: str = "#DCE3EB"
OFF_FILL: str = "#1F2A33"

THEME: dict[str, str] = {
    "primary": "#8FC7F2", "onPrimary": "#06283F", "primaryContainer": "#16466A", "onPrimaryContainer": "#CFE5F7",
    "background": "#101418", "onBackground": "#E2E6EA", "surface": "#181C20", "onSurface": "#E2E6EA",
    "surfaceVariant": "#2A3138", "onSurfaceVariant": "#BCC5CE", "outline": "#7B858F", "error": "#F2B8B5",
    "onError": "#601410", "positive": "#7FD6A2", "caution": "#F0C36B", "active": "#6BB1FF", "onSignal": "#101418",
    "agentIdle": "#5CFF8A", "agentWorking": "#FFC23D", "agentStopped": "#FF6B6B", "agentOther": "#B0BEC5",
}
TEXT_STYLES: dict[str, tuple[float, str]] = {
    "titleLarge": (20, "SemiBold"), "titleMedium": (16, "SemiBold"), "bodyLarge": (16, "Regular"),
    "bodyMedium": (14, "Regular"), "bodySmall": (12, "Regular"), "labelLarge": (14, "Medium"),
    "labelMedium": (12, "Medium"), "labelSmall": (12, "Regular"),
}
TONES: dict[str, str] = {
    "green": "#11301F", "lime": "#34420F", "red": "#421D1D", "orange": "#422C11", "blue": "#112842", "gray": "#1F2225",
    "dark": "#080B0D",
}
BUTTONS: dict[tuple[str, str], tuple[str, str]] = {
    ("connection", "active"): ("#163659", WHITE),
    ("connection", "inactive"): (OFF_FILL, TEXT_SOFT),
    ("connection", "connecting"): (OFF_FILL, TEXT_SOFT),
    ("mic", "active"): ("#974744", WHITE),
    ("mic", "inactive"): (OFF_FILL, TEXT_SOFT),
    ("voice", "active"): ("#17385C", WHITE),
    ("voice", "inactive"): (OFF_FILL, TEXT_SOFT),
}
LABELS: dict[tuple[str, str], str] = {
    ("connection", "active"): "Connected", ("connection", "inactive"): "Disconnected",
    ("connection", "connecting"): "Connecting", ("mic", "active"): "Mic", ("mic", "inactive"): "Mic",
    ("voice", "active"): "Voice", ("voice", "inactive"): "Voice",
}
ICONS: dict[str, str] = {
    "mic": "Mic icon", "voice": "Voice icon", "send": "Send icon", "copy": "Copy icon", "replay": "Replay icon",
    "phone": "Phone icon", "list": "List icon", "settings": "Settings icon",
}


def _caption(content: str) -> Box:
    return text(name="caption", content=content, size=12, color=TEXT_SOFT)


def tokens_page() -> Box:
    def section(title: str, rows: list[Box]) -> Box:
        return Box(name=title, axis=Axis.COLUMN, gap=8, children=[text(name="title", content=title, size=16, color=WHITE, style="SemiBold")] + rows)

    def row(name: str, token: Box) -> Box:
        return Box(name=name, axis=Axis.ROW, gap=12, counter_align=Align.CENTER, children=[token, _caption(content=token.name)])

    colors: list[Box] = [row(name=f"color {name}", token=Box(name=f"color/{name}", width=48, height=32, fill=value, radius=6,
                                                              stroke=OUTLINE_SOFT, stroke_width=1))
                         for name, value in THEME.items()]
    spacings: list[Box] = [row(name=f"spacing {name}", token=Box(name=f"spacing/{name}", width=value, height=16, fill=THEME["primary"]))
                           for name, value in {"xs": 4.0, "s": 8.0, "m": 12.0, "l": 16.0, "xl": 24.0}.items()]
    radii: list[Box] = [row(name=f"radius {name}", token=Box(name=f"radius/{name}", width=56, height=40, radius=value, fill=THEME["surfaceVariant"],
                                                              stroke=OUTLINE, stroke_width=1))
                        for name, value in {"s": 8.0, "m": 14.0, "l": 22.0}.items()]
    styles: list[Box] = [text(name=f"text/{name}", content=f"{name} {int(size)}", size=size, style=style, color=WHITE)
                         for name, (size, style) in TEXT_STYLES.items()]
    opacity: Box = row(name="opacity disabled", token=Box(name="opacity/disabled", width=48, height=32, fill=THEME["primary"], opacity=0.5))
    sheet: Box = Box(name="Tokens", axis=Axis.ROW, gap=48, padding=(32, 32, 32, 32), fill="#101418", position=(0, 0),
                     children=[section(title="Colours", rows=colors),
                               section(title="Spacing", rows=spacings),
                               section(title="Corner radius", rows=radii),
                               section(title="Text styles", rows=styles),
                               section(title="Opacity", rows=[opacity])])
    return Box(name="Tokens", kind=Kind.PAGE, children=[sheet])


@dataclass
class Library:
    page: Box
    buttons: dict[tuple[str, str], Box]
    device_items: dict[tuple[str, str], Box]
    bubbles: dict[str, Box]
    send: dict[str, Box]
    nav_items: dict[str, Box]
    backgrounds: dict[str, Box]
    device_panel: Box
    conversation_panel: Box
    command_field: Box
    status_area: Box
    nav_bar: Box
    nav_rail: Box


def _set(name: str, variants: list[Box], x: float, y: float) -> Box:
    gap: float = 16.0
    cursor: float = gap
    for variant in variants:
        variant.position = (gap, cursor)
        cursor += measure(box=variant)[1] + gap
    return Box(name=name, kind=Kind.COMPONENT_SET, position=(x, y), padding=(0, 0, gap, gap), children=variants)


def components_page() -> Library:
    buttons: dict[tuple[str, str], Box] = {}
    for (kind, state), (fill, content) in BUTTONS.items():
        children: list[Box] = []
        if kind != "connection":
            children.append(icon(name="icon", source=ICONS[kind], size=18, color=content))
        children.append(text(name="label", content=LABELS[(kind, state)], size=14, style="Medium", color=content))
        buttons[(kind, state)] = Box(
            name=f"kind={kind}, state={state}", kind=Kind.COMPONENT, width=116, height=61, axis=Axis.ROW, gap=7,
            padding=(8, 0, 8, 0), fill=fill, stroke=OUTLINE, stroke_width=1, radius=14,
            primary_align=Align.CENTER, counter_align=Align.CENTER, children=children,
        )

    device_items: dict[tuple[str, str], Box] = {}
    for chosen in ("true", "false"):
        for in_use in ("true", "false"):
            label: Box = text(name="label", content="Bluetooth headset" if in_use == "true" else "Automatic", size=14,
                              style="Bold" if in_use == "true" else "Regular",
                              color=THEME["active"] if in_use == "true" else TEXT_MAIN)
            parts: list[Box] = [label]
            if chosen == "false" and in_use == "false":
                label.text = "Car"
                parts.append(text(name="note", content="no voice link", size=12, color=THEME["caution"]))
            device_items[(chosen, in_use)] = Box(
                name=f"chosen={chosen}, inUse={in_use}", kind=Kind.COMPONENT, width=172, height=36, axis=Axis.COLUMN,
                padding=(8, 0, 8, 0), radius=8, fill="#181C2099" if chosen == "true" else None,
                primary_align=Align.CENTER, children=parts,
            )

    bubbles: dict[str, Box] = {}
    samples: dict[str, tuple[str, str]] = {
        "spoken": ("spoken · 10:19", "Count from 1 to 20."),
        "typed": ("typed · 10:20", "git status"),
        "reply": ("reply · 10:19", "One, two, three, four, five, six,\nseven, eight, nine, ten."),
        "notice": ("notice · 10:22", "The agent stopped."),
    }
    for kind, (header, body_text) in samples.items():
        user: bool = kind in ("spoken", "typed")
        header_color: str = TEXT_SOFT
        body: Box = Box(name="body", axis=Axis.COLUMN, grow=not user, children=[
            text(name="header", content=header, size=12, style="Medium", color=header_color),
            text(name="text", content=body_text, size=14 if kind == "notice" else 16, color=TEXT_MAIN),
        ])
        children = [body]
        if not user:
            children.append(Box(name="actions", axis=Axis.COLUMN, gap=0, children=[
                Box(name=name, width=36, height=36, axis=Axis.ROW, primary_align=Align.CENTER, counter_align=Align.CENTER,
                    children=[icon(name="glyph", source=ICONS[name], size=18, color=TEXT_MAIN)])
                for name in ("copy", "replay")
            ]))
        bubbles[kind] = Box(
            name=f"kind={kind}", kind=Kind.COMPONENT, axis=Axis.ROW, padding=(12, 8, 12, 8), radius=14,
            width=None if user else 340, max_width=320 if user else None,
            fill={"spoken": "#16466A4D", "typed": "#16466A4D", "reply": PANEL}.get(kind),
            children=children,
        )

    send: dict[str, Box] = {
        state: Box(name=f"state={state}", kind=Kind.COMPONENT, width=40, height=40, radius=20, axis=Axis.ROW,
                   primary_align=Align.CENTER, counter_align=Align.CENTER, fill=fill,
                   children=[icon(name="icon", source=ICONS["send"], size=22, color=color)])
        for state, (fill, color) in {"enabled": (THEME["primary"], THEME["onPrimary"]), "disabled": ("#263F57", "#8093A4")}.items()
    }

    nav_items: dict[str, Box] = {}
    for selected in ("true", "false"):
        on: bool = selected == "true"
        nav_items[selected] = Box(
            name=f"selected={selected}", kind=Kind.COMPONENT, width=120, height=80, axis=Axis.COLUMN, gap=4,
            padding=(0, 12, 0, 16), counter_align=Align.CENTER, children=[
                Box(name="indicator", width=64, height=32, radius=16, axis=Axis.ROW, primary_align=Align.CENTER,
                    counter_align=Align.CENTER, fill=THEME["primaryContainer"] if on else None,
                    children=[icon(name="icon", source=ICONS["phone"], size=24, color=THEME["onPrimaryContainer"] if on else TEXT_SOFT)]),
                text(name="label", content="Conversation" if on else "Commands", size=12, style="Medium",
                     color=THEME["primary"] if on else TEXT_SOFT),
            ])

    backgrounds: dict[str, Box] = {
        tone: Box(name=f"tone={tone}", kind=Kind.COMPONENT, width=384, height=720, fill=value) for tone, value in TONES.items()
    }

    device_panel: Box = Box(
        name="DevicePanel", kind=Kind.COMPONENT, width=180, axis=Axis.COLUMN, padding=(4, 4, 4, 4), fill=PANEL,
        stroke=OUTLINE_SOFT, stroke_width=1, radius=14, children=[
            text(name="title", content="Input", size=12, color=STATUS_TEXT),
            Box(name="items", axis=Axis.COLUMN, stretch=True, children=[
                instance(name="Automatic", of=device_items[("true", "false")], stretch=True),
                instance(name="Phone microphone", of=device_items[("false", "true")], stretch=True),
            ]),
        ])

    conversation_panel: Box = Box(
        name="ConversationPanel", kind=Kind.COMPONENT, width=360, height=420, axis=Axis.COLUMN, gap=5, padding=(6, 6, 6, 6),
        stroke=OUTLINE_SOFT, stroke_width=1, radius=15, primary_align=Align.END, children=[
            instance(name="spoken entry", of=bubbles["spoken"], align_self=Align.END),
            instance(name="reply entry", of=bubbles["reply"], stretch=True),
        ])

    command_field: Box = Box(
        name="CommandField", kind=Kind.COMPONENT, width=304, height=41, axis=Axis.ROW, padding=(15, 8, 15, 8),
        counter_align=Align.CENTER, fill=PANEL, stroke=OUTLINE_SOFT, stroke_width=1, radius=15,
        children=[text(name="placeholder", content="Type a command", size=16, color=TEXT_SOFT)])

    status_area: Box = Box(
        name="StatusArea", kind=Kind.COMPONENT, width=360, height=48, axis=Axis.ROW, children=[
            Box(name="lines", axis=Axis.COLUMN, grow=True, children=[
                text(name="agent", content="claude · idle · Listening · Connection test · voice_code_workspace", size=12,
                     color=STATUS_TEXT, line_height=16),
                text(name="action", content="Reads the file Theme.kt", size=12, style="Italic", color=STATUS_TEXT, line_height=16),
                text(name="error", content="The service is not available", size=12, color=THEME["error"], line_height=16),
            ]),
        ])

    nav_bar: Box = Box(
        name="NavBar", kind=Kind.COMPONENT, width=384, height=80, axis=Axis.ROW, fill=THEME["surfaceVariant"], children=[
            instance(name="Conversation", of=nav_items["true"], grow=True, stretch=True),
            instance(name="Commands", of=nav_items["false"], grow=True, stretch=True),
            instance(name="Settings", of=nav_items["false"], grow=True, stretch=True),
        ])

    nav_rail: Box = Box(
        name="NavRail", kind=Kind.COMPONENT, width=88, height=352, axis=Axis.COLUMN, fill=THEME["surfaceVariant"],
        primary_align=Align.CENTER, children=[
            instance(name="Conversation", of=nav_items["true"], stretch=True),
            instance(name="Commands", of=nav_items["false"], stretch=True),
            instance(name="Settings", of=nav_items["false"], stretch=True),
        ])

    flames: Box = Box(name="Flames", kind=Kind.COMPONENT, width=384, height=720, fill="#11301F", children=[
        Box(name="flame/edge", kind=Kind.RECTANGLE, width=40, height=40, radius=20, fill="#700E06", position=(24, 24)),
        Box(name="flame/middle", kind=Kind.RECTANGLE, width=40, height=40, radius=20, fill="#A33D08", position=(72, 24)),
        Box(name="flame/core", kind=Kind.RECTANGLE, width=40, height=40, radius=20, fill="#9F660C", position=(120, 24)),
        Box(name="flame/baseline", kind=Kind.RECTANGLE, width=384, height=2, fill="#F0C36B", position=(0, 720 - 144 - 1)),
    ])

    column_x: list[float] = [0, 440, 840, 1240, 1680, 2120]
    page_children: list[Box] = [
        _set(name="ControlButton", variants=list(buttons.values()), x=column_x[0], y=0),
        _set(name="DeviceItem", variants=list(device_items.values()), x=column_x[0], y=640),
        _set(name="SendButton", variants=list(send.values()), x=column_x[0], y=900),
        _set(name="NavItem", variants=list(nav_items.values()), x=column_x[0], y=1040),
        _set(name="Bubble", variants=list(bubbles.values()), x=column_x[1], y=0),
        _set(name="Background", variants=list(backgrounds.values()), x=column_x[3], y=0),
    ]
    for box, (x, y) in ((device_panel, (column_x[1], 560)), (command_field, (column_x[1], 760)),
                        (status_area, (column_x[1], 840)), (nav_bar, (column_x[1], 920)), (nav_rail, (column_x[1], 1040)),
                        (conversation_panel, (column_x[2], 0)), (flames, (column_x[2], 480))):
        box.position = (x, y)
        page_children.append(box)
    library: Library = Library(
        page=Box(name="Components", kind=Kind.PAGE, children=page_children), buttons=buttons, device_items=device_items,
        bubbles=bubbles, send=send, nav_items=nav_items, backgrounds=backgrounds, device_panel=device_panel,
        conversation_panel=conversation_panel, command_field=command_field, status_area=status_area, nav_bar=nav_bar,
        nav_rail=nav_rail,
    )
    return library


def screens_page(library: Library) -> Box:
    # The screen has no auto layout: the slot of the background lies under the content, and the bar is at the bottom.
    content: Box = Box(name="Content", width=384, height=720, axis=Axis.COLUMN, gap=8, padding=(12, 12, 12, 12), position=(0, 0), children=[
        instance(name="StatusArea", of=library.status_area, stretch=True),
        Box(name="ButtonRow", axis=Axis.ROW, gap=8, stretch=True, height=61, children=[
            instance(name="Connection", of=library.buttons[("connection", "active")], grow=True, stretch=True),
            instance(name="Mic", of=library.buttons[("mic", "active")], grow=True, stretch=True),
            instance(name="Voice", of=library.buttons[("voice", "active")], grow=True, stretch=True),
        ]),
        Box(name="DeviceRow", axis=Axis.ROW, gap=8, stretch=True, children=[
            instance(name="Input", of=library.device_panel, grow=True),
            instance(name="Output", of=library.device_panel, grow=True),
        ]),
        instance(name="ConversationPanel", of=library.conversation_panel, grow=True, stretch=True),
        Box(name="CommandBar", axis=Axis.ROW, gap=8, stretch=True, counter_align=Align.CENTER, children=[
            instance(name="CommandField", of=library.command_field, grow=True),
            instance(name="Send", of=library.send["disabled"]),
        ]),
    ])
    screen: Box = Box(name="screen/Conversation", width=384, height=800, position=(0, 0), fill="#101418", children=[
        instance(name="slot/background", of=library.backgrounds["green"], width=384, height=720),
        content,
        instance(name="NavBar", of=library.nav_bar, width=384, height=80),
    ])
    screen.children[0].position = (0, 0)
    screen.children[2].position = (0, 720)
    return Box(name="Screens", kind=Kind.PAGE, children=[screen, landscape_screen(library=library)])


def landscape_screen(library: Library) -> Box:
    """The view Conversation in landscape, from left to right: the bar of the views, the status and the conversation,
    the device lists, and the buttons Connection, Mic and Voice."""
    width: float = 832
    height: float = 352
    rail: float = 88
    content: Box = Box(name="Content", width=width - rail, height=height, axis=Axis.ROW, gap=8, padding=(12, 12, 12, 12),
                       position=(rail, 0), children=[
        Box(name="MainColumn", axis=Axis.COLUMN, gap=8, grow=True, stretch=True, children=[
            instance(name="StatusArea", of=library.status_area, stretch=True),
            instance(name="ConversationPanel", of=library.conversation_panel, grow=True, stretch=True),
            Box(name="CommandBar", axis=Axis.ROW, gap=8, stretch=True, counter_align=Align.CENTER, children=[
                instance(name="CommandField", of=library.command_field, grow=True),
                instance(name="Send", of=library.send["disabled"]),
            ]),
        ]),
        Box(name="DeviceColumn", width=160, axis=Axis.COLUMN, gap=8, stretch=True, children=[
            instance(name="Input", of=library.device_panel, grow=True, stretch=True),
            instance(name="Output", of=library.device_panel, grow=True, stretch=True),
        ]),
        Box(name="ButtonColumn", axis=Axis.COLUMN, gap=8, children=[
            instance(name="Connection", of=library.buttons[("connection", "active")]),
            instance(name="Mic", of=library.buttons[("mic", "active")]),
            instance(name="Voice", of=library.buttons[("voice", "active")]),
        ]),
    ])
    screen: Box = Box(name="screen/ConversationLandscape", width=width, height=height, position=(480, 0), fill="#101418",
                      children=[
        instance(name="slot/background", of=library.backgrounds["green"], width=width - rail, height=height),
        content,
        instance(name="NavRail", of=library.nav_rail, width=rail, height=height),
    ])
    screen.children[0].position = (rail, 0)
    screen.children[2].position = (0, 0)
    return screen


def _icon_sources(source: FigFile) -> dict[str, Node]:
    root: Node = build_tree(message=source.message)
    found: dict[str, Node] = {}

    def walk(node: Node) -> None:
        if node.name in ICONS.values() and node.name not in found:
            found[node.name] = node
        for child in node.children:
            walk(node=child)

    walk(node=root)
    missing: list[str] = [name for name in ICONS.values() if name not in found]
    if missing:
        raise ValueError(f"the source file has no icon layers {missing}")
    return found


def build(source_path: Path, target: Path) -> None:
    """Writes the design file `target`. `source_path` is an earlier Figma file of the app, with its icons."""
    source: FigFile = read_fig(path=source_path)
    emitter: Emitter = Emitter(icons=_icon_sources(source=source))
    library: Library = components_page()
    pages: list[Box] = [tokens_page(), library.page, screens_page(library=library)]
    for page in pages:
        for child in page.children:
            width, height = measure(box=child)
            x, y = child.position or (0.0, 0.0)
            place(box=child, x=x, y=y, width=width, height=height)
    for page in pages:
        emitter.assign(box=page)
    changes: Value | None = source.message.get("nodeChanges")
    if not isinstance(changes, list):
        raise ValueError("the source file has no layers")
    kept: list[dict[str, Value]] = []
    document: dict[str, Value] | None = None
    for change in changes:
        if not isinstance(change, dict):
            continue
        if change.get("type") == "DOCUMENT":
            document = change
            kept.append(change)
        elif change.get("name") == "Internal Only Canvas":
            change_copy: dict[str, Value] = dict(change)
            change_copy["parentIndex"] = {"guid": {"sessionID": 0, "localID": 0}, "position": _position_key(index=len(pages))}
            kept.append(change_copy)
    if document is None:
        raise ValueError("the source file has no document layer")
    document_guid: Value | None = document.get("guid")
    if not isinstance(document_guid, dict):
        raise ValueError("the document layer has no id")
    session: Value | None = document_guid.get("sessionID")
    local: Value | None = document_guid.get("localID")
    if not isinstance(session, int) or not isinstance(local, int):
        raise ValueError("the document layer has no id")
    emitter.nodes = kept
    for position, page in enumerate(pages):
        emitter.emit(box=page, parent=(session, local), index=position, parent_box=None)
    source.message["nodeChanges"] = list(emitter.nodes)
    write_fig(path=target, fig=source, file_name="Voice Code design")
