"""Writes the first editable design file: the pages Tokens, Components and Screens with the named layers of the app, in dp.

An earlier Figma file of the app gives the format of the file and its document layer.
"""

from dataclasses import dataclass, field
from enum import Enum
from pathlib import Path

from figma_design.fig_file import FigFile, read_fig, write_fig
from figma_design.icons import VIEWPORT, VectorNetwork, vector_network
from figma_design.kiwi import Value
from figma_design.tree import Axis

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
    # A radial gradient: the colour stays opaque up to this part of the radius and is transparent at the edge.
    core: float | None = None
    # The glow outside of the contour: its colour, and its reach as the width of an outside stroke.
    glow: str | None = None
    glow_reach: float = 0.0
    opacity: float = 1.0
    # The frame hides the parts of its layers that are outside of it.
    clip: bool = False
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
        return box.width or width, box.height or height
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


def _circle_paint(color: str, core: float) -> dict[str, Value]:
    red, green, blue = (int(color[index:index + 2], 16) / 255 for index in (1, 3, 5))
    return {
        "type": "GRADIENT_RADIAL",
        "stops": [
            {"color": {"r": red, "g": green, "b": blue, "a": 1.0}, "position": core},
            {"color": {"r": red, "g": green, "b": blue, "a": 0.0}, "position": 1.0},
        ],
        "transform": {"m00": 1.0, "m01": 0.0, "m02": 0.0, "m10": 0.0, "m11": 1.0, "m12": 0.0},
        "opacity": 1.0,
        "visible": True,
        "blendMode": "NORMAL",
    }


def _position_key(index: int) -> str:
    # The order of the siblings: Figma sorts these keys as text.
    return chr(34 + index // 90) + chr(34 + index % 90)


class Emitter:
    def __init__(self) -> None:
        self.next_id: int = 1
        self.nodes: list[dict[str, Value]] = []
        self.blobs: list[Value] = []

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
        if box.fill and box.core is not None:
            node["fillPaints"] = [_circle_paint(color=box.fill, core=box.core)]
        else:
            node["fillPaints"] = [_paint(color=box.fill)] if box.fill else []
        if box.stroke:
            node["strokePaints"] = [_paint(color=box.stroke)]
            node["strokeWeight"] = box.stroke_width
            node["strokeAlign"] = "INSIDE"
        if box.glow:
            node["strokePaints"] = [_paint(color=box.glow)]
            node["strokeWeight"] = box.glow_reach
            node["strokeAlign"] = "OUTSIDE"
        if box.radius:
            node["cornerRadius"] = box.radius
            for corner in ("TopLeft", "TopRight", "BottomLeft", "BottomRight"):
                node[f"rectangle{corner}CornerRadius"] = box.radius
        if box.kind != Kind.RECTANGLE:
            node["frameMaskDisabled"] = not box.clip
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
            # A frame that fills its parent does not get its size from its own content.
            in_row: bool = parent_box is not None and parent_box.axis == Axis.ROW
            in_column: bool = parent_box is not None and parent_box.axis == Axis.COLUMN
            fixed_width: bool = box.width is not None or (box.grow and in_row) or (box.stretch and in_column)
            fixed_height: bool = box.height is not None or (box.grow and in_column) or (box.stretch and in_row)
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
        network: VectorNetwork = vector_network(name=box.icon)
        scale: float = box.w / VIEWPORT
        node.update({"type": "FRAME", "fillPaints": [], "frameMaskDisabled": False})
        self.nodes.append(node)
        guid: tuple[int, int] = self.new_guid()
        self.blobs.append({"bytes": network.blob})
        self.nodes.append({
            "guid": {"sessionID": guid[0], "localID": guid[1]},
            "phase": "CREATED",
            "parentIndex": {"guid": {"sessionID": box.guid[0], "localID": box.guid[1]}, "position": _position_key(index=0)},
            "type": "VECTOR",
            "name": "Vector",
            "visible": True,
            "opacity": 1.0,
            "size": {"x": network.size[0] * scale, "y": network.size[1] * scale},
            "transform": {"m00": 1.0, "m01": 0.0, "m02": network.offset[0] * scale, "m10": 0.0, "m11": 1.0, "m12": network.offset[1] * scale},
            "fillPaints": [_paint(color=box.fill or WHITE)],
            "horizontalConstraint": "SCALE",
            "verticalConstraint": "SCALE",
            "vectorData": {
                "vectorNetworkBlob": len(self.blobs) - 1,
                "normalizedSize": {"x": network.size[0], "y": network.size[1]},
            },
        })


# The design -----------------------------------------------------------------------------------------------------

WHITE: str = "#FFFFFF"
OUTLINE: str = "#73818E"
OUTLINE_SOFT: str = "#73818E4D"
PANEL: str = "#2A31384D"
GLOW: str = "#FFFFFF2E"
GLOW_REACH: float = 14.0
# The glow of the chosen device, and the name of the device in use.
ITEM_GLOW: str = "#FFFFFFCC"
ITEM_GLOW_REACH: float = 5
ITEM_IN_USE: str = "#4DF07A"
DIM: str = "#98A1AA"
BEHIND_POPUP: float = 0.35
TEXT_MAIN: str = "#E2E6EA"
TEXT_SOFT: str = "#BCC5CE"
STATUS_TEXT: str = "#DCE3EB"

THEME: dict[str, str] = {
    "primary": "#8FC7F2", "onPrimary": "#06283F", "primaryContainer": "#16466A", "onPrimaryContainer": "#CFE5F7",
    "background": "#101418", "onBackground": "#E2E6EA", "surface": "#181C20", "onSurface": "#E2E6EA",
    "surfaceVariant": "#2A3138", "onSurfaceVariant": "#BCC5CE", "outline": "#7B858F", "error": "#F2B8B5",
    "onError": "#601410", "caution": "#F0C36B",
    "agentIdle": "#5CFF8A", "agentWorking": "#FFC23D", "agentStopped": "#FF6B6B", "agentOther": "#B0BEC5",
}
TEXT_STYLES: dict[str, tuple[float, str]] = {
    "titleLarge": (20, "SemiBold"), "titleMedium": (16, "SemiBold"), "bodyLarge": (16, "Regular"),
    "bodyMedium": (14, "Regular"), "bodySmall": (12, "Regular"), "labelLarge": (14, "Medium"),
    "labelMedium": (12, "Medium"), "labelSmall": (12, "Regular"),
}
# Each state: the background and the animated circle.
TONES: dict[str, tuple[str, str]] = {
    "green": ("#05160C", "#11301F"), "lime": ("#192104", "#34420F"), "red": ("#210B0B", "#421D1D"),
    "orange": ("#211405", "#422C11"), "blue": ("#051221", "#112842"), "gray": ("#0C0E10", "#1F2225"),
    "dark": ("#020304", "#080B0D"),
}
CIRCLES: dict[str, str] = {"white": WHITE, "blue": "#5CAAFF", "red": "#FF625A", "green": "#4DF07A"}
BUTTONS: list[tuple[str, str, str]] = [
    ("Connection", "blue", "plug"), ("Mic", "red", "mic"), ("Voice", "green", "voice"), ("Devices", "white", "bluetooth"),
    ("Guard", "white", "exclamation"), ("Chats", "white", "chats"), ("Menu", "white", "menu"),
]
CAR_SCALE: float = 1.375
# The peak of the highlight of the spoken words: the colour of the text, and the glow around it.
HIGHLIGHT: str = "#FFD54F"
HIGHLIGHT_GLOW: str = WHITE
HIGHLIGHT_GLOW_REACH: float = 6.0
# The app draws a circle with dots. The layer opacity gives about the same brightness, and the white icon stays visible on white.
CIRCLE_LOOK: float = 0.45


def _caption(content: str) -> Box:
    return text(name="caption", content=content, size=12, color=TEXT_SOFT)


def _section(title: str, rows: list[Box]) -> Box:
    return Box(name=title, axis=Axis.COLUMN, gap=8, children=[text(name="title", content=title, size=16, color=WHITE, style="SemiBold")] + rows)


def _row(name: str, token: Box) -> Box:
    return Box(name=name, axis=Axis.ROW, gap=12, counter_align=Align.CENTER, children=[token, _caption(content=token.name)])


def car_bubble_style() -> Box:
    """The text style of the text of a bubble on the screen of a car."""
    return text(name="text/carBubble", content="carBubble 33", size=33, color=WHITE)


def highlight_section() -> Box:
    """The section of the page Tokens with the peak of the highlight: its fill and its glow."""
    peak: Box = Box(name="highlight/peak", width=48, height=32, fill=HIGHLIGHT, radius=6, glow=HIGHLIGHT_GLOW, glow_reach=HIGHLIGHT_GLOW_REACH)
    return _section(title="Highlight", rows=[_row(name="highlight peak", token=peak)])


def tokens_page() -> Box:
    colors: list[Box] = [_row(name=f"color {name}", token=Box(name=f"color/{name}", width=48, height=32, fill=value, radius=6,
                                                              stroke=OUTLINE_SOFT, stroke_width=1))
                         for name, value in THEME.items()]
    spacings: list[Box] = [_row(name=f"spacing {name}", token=Box(name=f"spacing/{name}", width=value, height=16, fill=THEME["primary"]))
                           for name, value in {"xs": 4.0, "s": 8.0, "m": 12.0, "l": 16.0, "xl": 24.0}.items()]
    radii: list[Box] = [_row(name=f"radius {name}", token=Box(name=f"radius/{name}", width=56, height=40, radius=value, fill=THEME["surfaceVariant"],
                                                              stroke=OUTLINE, stroke_width=1))
                        for name, value in {"s": 8.0, "m": 14.0, "l": 22.0}.items()]
    sizes: list[Box] = [_row(name="size dot", token=Box(name="size/dot", width=1, height=1, fill=WHITE)),
                        _row(name="size popup", token=Box(name="size/popupMax", width=480, height=360, radius=14, fill=PANEL))]
    styles: list[Box] = [text(name=f"text/{name}", content=f"{name} {int(size)}", size=size, style=style, color=WHITE)
                         for name, (size, style) in TEXT_STYLES.items()]
    styles.append(text(name="text/carEntry", content="carEntry 22", size=22, color=WHITE))
    styles.append(car_bubble_style())
    opacities: list[Box] = [_row(name=f"opacity {name}", token=Box(name=f"opacity/{name}", width=48, height=32, fill=THEME["primary"], opacity=value))
                            for name, value in {"disabled": 0.5, "behindPopup": BEHIND_POPUP}.items()]
    sheet: Box = Box(name="Tokens", axis=Axis.ROW, gap=48, padding=(32, 32, 32, 32), fill="#101418", position=(0, 0),
                     children=[_section(title="Colours", rows=colors),
                               _section(title="Spacing", rows=spacings),
                               _section(title="Corner radius", rows=radii),
                               _section(title="Text styles", rows=styles),
                               _section(title="Opacity", rows=opacities),
                               _section(title="Sizes", rows=sizes),
                               highlight_section()])
    return Box(name="Tokens", kind=Kind.PAGE, children=[sheet])


@dataclass
class Library:
    page: Box
    device_panels: dict[str, Box]
    bubbles: dict[str, Box]
    fields: dict[str, Box]
    backgrounds: dict[str, Box]
    popup: Box
    conversation_panel: Box
    entry_actions: Box
    status_area: Box
    work_status: Box


def _set(name: str, variants: list[Box], x: float, y: float) -> Box:
    gap: float = 16.0
    cursor: float = gap
    for variant in variants:
        variant.position = (gap, cursor)
        cursor += measure(box=variant)[1] + gap
    return Box(name=name, kind=Kind.COMPONENT_SET, position=(x, y), padding=(0, 0, gap, gap), children=variants)


def _button(name: str, circle: str, source: str, kind: Kind = Kind.FRAME, opacity: float = 1.0, size: float = 48) -> Box:
    children: list[Box] = [
        Box(name="circle", kind=Kind.RECTANGLE, width=52, height=52, radius=26, fill=CIRCLES[circle], core=0.3, opacity=CIRCLE_LOOK,
            position=((size - 52) / 2, (size - 52) / 2)),
        Box(name="icon", kind=Kind.ICON, icon=source, width=22, height=22, fill=WHITE, position=((size - 22) / 2, (size - 22) / 2)),
    ]
    return Box(name=name, kind=kind, width=size, height=size, opacity=opacity, children=children)


def _bubble(name: str, kind: str, header: str, content: str, component: bool, scale: float = 1.0) -> Box:
    user: bool = kind in ("spoken", "typed")
    fill: str | None = {"spoken": "#16466A4D", "typed": "#16466A4D", "reply": PANEL}.get(kind)
    return Box(
        name=name, kind=Kind.COMPONENT if component else Kind.FRAME, axis=Axis.ROW, padding=(12 * scale, 8 * scale, 12 * scale, 8 * scale),
        radius=14 * scale, width=None if user or not component else 340, max_width=320 * scale if user else None, fill=fill,
        stretch=not user and not component, align_self=Align.END if user and not component else None, children=[
            Box(name="body", axis=Axis.COLUMN, grow=not user, children=[
                text(name="header", content=header, size=12 * scale, style="Medium", color=TEXT_SOFT),
                text(name="text", content=content, size=(14 if kind == "notice" else 16) * scale, color=TEXT_MAIN),
            ]),
        ],
    )


def _action(name: str, scale: float = 1.0) -> Box:
    return Box(name=name, width=32 * scale, height=24 * scale, axis=Axis.ROW, primary_align=Align.CENTER, counter_align=Align.CENTER,
               children=[icon(name="glyph", source=name, size=14 * scale, color=TEXT_MAIN)])


def components_page() -> Library:
    buttons: list[Box] = [
        _button(name=f"circle={circle}", circle=circle, source=source, kind=Kind.COMPONENT)
        for circle, source in {"white": "exclamation", "blue": "plug", "red": "mic", "green": "voice"}.items()
    ]

    device_items: dict[tuple[str, str], Box] = {}
    for chosen in ("true", "false"):
        for in_use in ("true", "false"):
            color: str = ITEM_IN_USE if in_use == "true" else WHITE if chosen == "true" else DIM
            sample: str = {("true", "false"): "Automatic", ("false", "true"): "Phone microphone", ("true", "true"): "Headset"}.get((chosen, in_use), "Car")
            parts: list[Box] = [text(name="label", content=sample, size=14, color=color)]
            if color == DIM:
                parts.append(text(name="note", content="no voice link", size=12, color=THEME["caution"]))
            device_items[(chosen, in_use)] = Box(
                name=f"chosen={chosen}, inUse={in_use}", kind=Kind.COMPONENT, width=138, height=34, axis=Axis.COLUMN,
                padding=(8, 0, 8, 0), radius=8, glow=ITEM_GLOW if chosen == "true" else None, glow_reach=ITEM_GLOW_REACH if chosen == "true" else 0,
                primary_align=Align.CENTER, children=parts,
            )

    bubbles: dict[str, Box] = {
        kind: _bubble(name=f"kind={kind}", kind=kind, header=header, content=content, component=True)
        for kind, (header, content) in {
            "spoken": ("spoken · 10:19", "Count from 1 to 20."),
            "typed": ("typed · 10:20", "git status"),
            "reply": ("reply · 10:19", "One, two, three, four, five, six,\nseven, eight, nine, ten."),
            "notice": ("notice · 10:22", "The agent stopped."),
        }.items()
    }
    entry_actions: Box = Box(name="EntryActions", kind=Kind.COMPONENT, axis=Axis.ROW, gap=4, children=[_action(name="copy"), _action(name="replay")])

    fields: dict[str, Box] = {
        state: Box(
            name=f"state={state}", kind=Kind.COMPONENT, width=312, height=41, axis=Axis.ROW, padding=(15, 8, 15, 8),
            counter_align=Align.CENTER, fill=PANEL if state == "text" else None, glow=GLOW, glow_reach=GLOW_REACH, radius=15,
            children=[text(name="placeholder" if state == "empty" else "text", content="Type a command" if state == "empty" else "run the tests",
                           size=16, color=TEXT_SOFT if state == "empty" else TEXT_MAIN)])
        for state in ("empty", "text")
    }

    backgrounds: dict[str, Box] = {
        tone: Box(name=f"tone={tone}", kind=Kind.COMPONENT, width=384, height=800, fill=fill, children=[
            Box(name="circle", kind=Kind.RECTANGLE, width=320, height=320, radius=160, fill=circle, position=(32, 240)),
        ]) for tone, (fill, circle) in TONES.items()
    }

    def device_panel(name: str, items: list[tuple[str, str]], component: bool) -> Box:
        return Box(
            name=name, kind=Kind.COMPONENT if component else Kind.FRAME, width=156, axis=Axis.COLUMN, padding=(4, 4, 4, 4),
            glow=GLOW, glow_reach=GLOW_REACH, radius=14, children=[
                text(name="title", content=name if not component else "Input", size=12, color=STATUS_TEXT),
                Box(name="items", axis=Axis.COLUMN, stretch=True, height=132, gap=10, padding=(5, 5, 5, 5), children=[
                    instance(name=f"item {index + 1}", of=device_items[item], stretch=True) for index, item in enumerate(items)
                ]),
            ])

    input_items: list[tuple[str, str]] = [("true", "false"), ("false", "true")]
    component_panel: Box = device_panel(name="DevicePanel", items=input_items, component=True)

    popup: Box = Box(
        name="Popup", kind=Kind.COMPONENT, width=200, axis=Axis.COLUMN, padding=(8, 8, 8, 8), glow=GLOW, glow_reach=GLOW_REACH,
        radius=14, children=[
            Box(name=label, axis=Axis.ROW, gap=12, padding=(12, 12, 12, 12), stretch=True, counter_align=Align.CENTER, children=[
                icon(name="glyph", source=source, size=24, color=TEXT_MAIN), text(name="label", content=label, size=16, color=TEXT_MAIN),
            ]) for label, source in (
                ("Commands", "list"), ("App settings", "settings"), ("User settings", "person"), ("Exit application", "exit"),
            )
        ])

    work_status: Box = Box(name="WorkStatus", kind=Kind.COMPONENT, width=360, axis=Axis.COLUMN, padding=(12, 0, 12, 8), children=[
        text(name="work", content="idle · Listening · Read the file Theme.kt", size=12, color=STATUS_TEXT, line_height=16),
        text(name="background", content="Background tasks unknown", size=12, color=STATUS_TEXT, line_height=16),
        text(name="error", content="The service is not available", size=12, color=THEME["error"], line_height=16),
    ])

    conversation_panel: Box = Box(
        name="ConversationPanel", kind=Kind.COMPONENT, width=360, height=420, axis=Axis.COLUMN, gap=5, padding=(6, 6, 6, 6),
        glow=GLOW, glow_reach=GLOW_REACH, radius=15, primary_align=Align.END, children=[
            instance(name="spoken entry", of=bubbles["spoken"], align_self=Align.END),
            instance(name="reply entry", of=bubbles["reply"], stretch=True),
            instance(name="reply actions", of=entry_actions),
            instance(name="WorkStatus", of=work_status, stretch=True),
        ])

    status_area: Box = Box(name="StatusArea", kind=Kind.COMPONENT, width=360, axis=Axis.COLUMN, children=[
        text(name=name, content=content, size=12, color=STATUS_TEXT, line_height=16) for name, content in (
            ("connection", "Connected · Phone mic · Speakerphone"),
            ("agent", "claude · model unknown · effort unknown · context unknown"),
            ("chat", "Connection test · voice_code_workspace"),
        )
    ])

    close_bar: Box = Box(name="CloseBar", kind=Kind.COMPONENT, width=384, axis=Axis.ROW, padding=(8, 8, 8, 8), fill=THEME["background"],
                         primary_align=Align.CENTER, children=[_button(name="Close", circle="white", source="close")])

    flames: Box = Box(name="Flames", kind=Kind.COMPONENT, width=384, height=720, fill="#11301F", children=[
        Box(name="flame/edge", kind=Kind.RECTANGLE, width=40, height=40, radius=20, fill="#700E06", position=(24, 24)),
        Box(name="flame/middle", kind=Kind.RECTANGLE, width=40, height=40, radius=20, fill="#A33D08", position=(72, 24)),
        Box(name="flame/core", kind=Kind.RECTANGLE, width=40, height=40, radius=20, fill="#9F660C", position=(120, 24)),
        Box(name="flame/baseline", kind=Kind.RECTANGLE, width=384, height=2, fill="#F0C36B", position=(0, 720 - 144 - 1)),
    ])

    column_x: list[float] = [0, 440, 880, 1320]
    page_children: list[Box] = [
        _set(name="RoundButton", variants=buttons, x=column_x[0], y=0),
        _set(name="DeviceItem", variants=list(device_items.values()), x=column_x[0], y=320),
        _set(name="CommandField", variants=list(fields.values()), x=column_x[0], y=600),
        _set(name="Bubble", variants=list(bubbles.values()), x=column_x[1], y=0),
        _set(name="Background", variants=list(backgrounds.values()), x=column_x[3], y=0),
    ]
    for box, (x, y) in ((entry_actions, (column_x[1], 360)), (component_panel, (column_x[1], 440)), (popup, (column_x[1], 660)),
                        (status_area, (column_x[1], 840)), (work_status, (column_x[1], 920)), (close_bar, (column_x[1], 1000)),
                        (conversation_panel, (column_x[2], 20)), (flames, (column_x[2], 500))):
        box.position = (x, y)
        page_children.append(box)
    return Library(
        page=Box(name="Components", kind=Kind.PAGE, children=page_children),
        device_panels={
            "Input": device_panel(name="Input", items=input_items, component=False),
            "Output": device_panel(name="Output", items=[("true", "false"), ("false", "false"), ("false", "true")], component=False),
        },
        bubbles=bubbles, fields=fields, backgrounds=backgrounds, popup=popup, conversation_panel=conversation_panel,
        entry_actions=entry_actions, status_area=status_area, work_status=work_status,
    )


def _bar(name: str, axis: Axis, active: str | None = None, menu: bool = True, gap: float = 4.0) -> Box:
    """The buttons in their order. The button of the open popup is green."""
    return Box(name=name, axis=axis, gap=gap, stretch=True, primary_align=Align.CENTER, children=[
        _button(name=label, circle="green" if label == active else circle, source=source)
        for label, circle, source in BUTTONS if menu or label != "Menu"
    ])


def _main(library: Library, command_bar: bool, behind_popup: bool = False, car: bool = False) -> Box:
    opacity: float = BEHIND_POPUP if behind_popup else 1.0
    # Figma can drop an own opacity of an instance: the frame around it has the opacity.
    panel: Box = Box(name="ConversationPanel", axis=Axis.COLUMN, grow=True, stretch=True, children=[
        instance(name="ConversationPanel", of=library.conversation_panel, grow=True, stretch=True),
    ])
    if car:
        # The entries of the car view are larger, and they have no icon Copy.
        panel = Box(name="ConversationPanel", axis=Axis.COLUMN, gap=5, padding=(6, 6, 6, 6), glow=GLOW, glow_reach=GLOW_REACH, radius=15,
                    grow=True, stretch=True, primary_align=Align.END, children=[
            _bubble(name="spoken entry", kind="spoken", header="spoken · 10:19", content="Count from 1 to 20.", component=False, scale=CAR_SCALE),
            _bubble(name="reply entry", kind="reply", header="reply · 10:19", content="One, two, three, four, five, six, seven.",
                    component=False, scale=CAR_SCALE),
            _action(name="replay", scale=CAR_SCALE),
        ])
    panel.opacity = opacity
    children: list[Box] = [instance(name="StatusArea", of=library.status_area, stretch=True), panel]
    if command_bar:
        children.append(Box(name="CommandBar", axis=Axis.ROW, gap=8, stretch=True, counter_align=Align.CENTER, opacity=opacity, children=[
            instance(name="CommandField", of=library.fields["empty"], grow=True),
            _button(name="Send", circle="white", source="send", opacity=0.5, size=40),
        ]))
    return Box(name="Main", axis=Axis.COLUMN, gap=14, grow=True, stretch=True, children=children)


def _background(library: Library, width: float, height: float) -> Box:
    """The background of a screen. Figma can drop an own size of an instance: a screen of another size gets own layers."""
    tone: Box = library.backgrounds["green"]
    fill, circle = TONES["green"]
    layers: list[Box] = [instance(name="tone", of=tone)] if measure(box=tone) == (width, height) else [
        Box(name="circle", kind=Kind.RECTANGLE, width=320, height=320, radius=160, fill=circle, position=((width - 320) / 2, (height - 320) / 2)),
    ]
    return Box(name="slot/background", width=width, height=height, position=(0, 0), fill=fill, clip=True, children=layers)


def _screen(library: Library, name: str, x: float, y: float, width: float, height: float, content: Box, popups: Box | None = None) -> Box:
    content.width, content.height, content.position = width, height, (0, 0)
    slot: Box = _background(library=library, width=width, height=height)
    children: list[Box] = [slot, content]
    if popups is not None:
        popups.width = width - 24
        popups.position = (12, height - 12 - 48 - 8 - measure(box=popups)[1])
        children.append(popups)
    return Box(name=name, width=width, height=height, position=(x, y), fill="#101418", children=children)


def _portrait(library: Library, active: str | None) -> Box:
    return Box(name="Content", axis=Axis.COLUMN, gap=8, padding=(12, 12, 12, 12), children=[
        _main(library=library, command_bar=True, behind_popup=active is not None),
        _bar(name="ButtonBar", axis=Axis.ROW, active=active),
    ])


def _popups(children: list[Box], align: Align = Align.START) -> Box:
    return Box(name="Popups", axis=Axis.ROW, gap=28, padding=(12, 12, 12, 12), primary_align=align, children=children)


def screens_page(library: Library) -> Box:
    """The view Conversation in portrait, alone and with each popup, in landscape, and on the screen of a car."""
    chats: Box = Box(
        name="Chats", axis=Axis.COLUMN, padding=(8, 8, 8, 8), glow=GLOW, glow_reach=GLOW_REACH, radius=14, grow=True,
        children=[text(name="title", content="Chats", size=12, color=STATUS_TEXT)] + [
            Box(name=f"chat {index + 1}", axis=Axis.ROW, padding=(8, 12, 8, 12), stretch=True,
                children=[text(name="label", content=label, size=14, color=TEXT_MAIN)])
            for index, label in enumerate(("New chat", "New chat in…", "Fix the tests (current): voice_code", "Plan the release: deployment"))
        ])
    lists: list[Box] = list(library.device_panels.values())
    for panel in lists:
        panel.width = None
        panel.grow = True
    popups: list[tuple[str, str | None, Box | None]] = [
        ("screen/Conversation", None, None),
        ("screen/ConversationDevices", "Devices", _popups(children=lists)),
        ("screen/ConversationChats", "Chats", _popups(children=[chats])),
        ("screen/ConversationMenu", "Menu", _popups(children=[instance(name="Menu", of=library.popup)], align=Align.END)),
    ]
    screens: list[Box] = [
        _screen(library=library, name=name, x=index * 464, y=0, width=384, height=800, content=_portrait(library=library, active=active), popups=popup)
        for index, (name, active, popup) in enumerate(popups)
    ]
    landscape: Box = Box(name="Content", axis=Axis.ROW, gap=12, padding=(12, 12, 12, 12), children=[
        _main(library=library, command_bar=True), _bar(name="ButtonColumn", axis=Axis.COLUMN),
    ])
    car: Box = Box(name="Content", axis=Axis.COLUMN, gap=8, padding=(12, 12, 12, 12), children=[
        _main(library=library, command_bar=False, car=True),
        _bar(name="ButtonBar", axis=Axis.ROW, menu=False, gap=24),
    ])
    screens.append(_screen(library=library, name="screen/ConversationLandscape", x=0, y=880, width=832, height=384, content=landscape))
    screens.append(_screen(library=library, name="screen/ConversationCar", x=928, y=880, width=800, height=480, content=car))
    return Box(name="Screens", kind=Kind.PAGE, children=screens)


def build(source_path: Path, target: Path) -> None:
    """Writes the design file `target`. `source_path` is an earlier Figma file of the app."""
    source: FigFile = read_fig(path=source_path)
    emitter: Emitter = Emitter()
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
    source.message["blobs"] = list(emitter.blobs)
    write_fig(path=target, fig=source, file_name="Voice Code design")
