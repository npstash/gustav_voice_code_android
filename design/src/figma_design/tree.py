"""The layers of a Figma file as a tree, with typed access to the properties that the app reads."""

from dataclasses import dataclass, field
from enum import Enum

from figma_design.kiwi import Value

FONT_WEIGHTS: dict[str, int] = {
    "thin": 100,
    "extralight": 200,
    "light": 300,
    "regular": 400,
    "medium": 500,
    "semibold": 600,
    "bold": 700,
    "extrabold": 800,
    "black": 900,
}


class Axis(Enum):
    ROW = "row"
    COLUMN = "column"


@dataclass(frozen=True)
class Color:
    """A colour with the channels and the opacity from 0 to 1."""

    red: float
    green: float
    blue: float
    alpha: float

    def hex(self) -> str:
        channels: list[float] = [self.red, self.green, self.blue]
        text: str = "#" + "".join(f"{round(channel * 255):02X}" for channel in channels)
        if round(self.alpha * 255) != 255:
            text += f"{round(self.alpha * 255):02X}"
        return text


@dataclass(frozen=True)
class GradientStop:
    color: Color
    position: float


def _color(value: Value | None) -> Color | None:
    if not isinstance(value, dict):
        return None
    channels: list[float] = []
    for channel in ("r", "g", "b", "a"):
        number: Value | None = value.get(channel)
        channels.append(float(number) if isinstance(number, (int, float)) else 1.0)
    return Color(red=channels[0], green=channels[1], blue=channels[2], alpha=channels[3])


@dataclass(frozen=True)
class Padding:
    start: float
    top: float
    end: float
    bottom: float


@dataclass
class Node:
    guid: tuple[int, int]
    parent: tuple[int, int] | None
    position: str
    type: str
    name: str
    raw: dict[str, Value]
    children: list["Node"] = field(default_factory=list)

    def child(self, name: str) -> "Node | None":
        for node in self.children:
            if node.name == name:
                return node
        return None

    def number(self, key: str, default: float) -> float:
        value: Value | None = self.raw.get(key)
        if isinstance(value, bool) or not isinstance(value, (int, float)):
            return default
        return float(value)

    def text(self, key: str) -> str | None:
        value: Value | None = self.raw.get(key)
        return value if isinstance(value, str) else None

    def vector(self, key: str) -> tuple[float, float] | None:
        value: Value | None = self.raw.get(key)
        if not isinstance(value, dict):
            return None
        x: Value | None = value.get("x")
        y: Value | None = value.get("y")
        if isinstance(x, (int, float)) and isinstance(y, (int, float)):
            return float(x), float(y)
        return None

    @property
    def visible(self) -> bool:
        return self.raw.get("visible") is not False

    @property
    def size(self) -> tuple[float, float]:
        return self.vector(key="size") or (0.0, 0.0)

    @property
    def offset(self) -> tuple[float, float]:
        """The position inside the parent."""
        transform: Value | None = self.raw.get("transform")
        if not isinstance(transform, dict):
            return 0.0, 0.0
        x: Value | None = transform.get("m02")
        y: Value | None = transform.get("m12")
        return (float(x) if isinstance(x, (int, float)) else 0.0, float(y) if isinstance(y, (int, float)) else 0.0)

    def paint(self, key: str) -> Color | None:
        """The first visible solid paint of `fillPaints` or `strokePaints`, with its opacity."""
        paints: Value | None = self.raw.get(key)
        if not isinstance(paints, list):
            return None
        for paint in paints:
            if not isinstance(paint, dict) or paint.get("visible") is False or paint.get("type") != "SOLID":
                continue
            base: Color | None = _color(value=paint.get("color"))
            if base is None:
                continue
            opacity: Value | None = paint.get("opacity")
            alpha: float = base.alpha * (float(opacity) if isinstance(opacity, (int, float)) else 1.0)
            return Color(red=base.red, green=base.green, blue=base.blue, alpha=alpha)
        return None

    def radial_stop(self) -> "GradientStop | None":
        """The colour in the middle of the first visible radial gradient of the fill, and the place where this colour ends."""
        paints: Value | None = self.raw.get("fillPaints")
        if not isinstance(paints, list):
            return None
        for paint in paints:
            if not isinstance(paint, dict) or paint.get("visible") is False or paint.get("type") != "GRADIENT_RADIAL":
                continue
            stops: Value | None = paint.get("stops")
            found: list[GradientStop] = []
            for stop in stops if isinstance(stops, list) else []:
                color: Color | None = _color(value=stop.get("color")) if isinstance(stop, dict) else None
                position: Value | None = stop.get("position", 0.0) if isinstance(stop, dict) else None
                if color is not None and isinstance(position, (int, float)):
                    found.append(GradientStop(color=color, position=float(position)))
            if found:
                middle: Color = min(found, key=lambda stop: stop.position).color
                return GradientStop(color=middle, position=max(stop.position for stop in found if stop.color.hex() == middle.hex()))
        return None

    def other_paint(self, key: str) -> str | None:
        """The type of the first visible paint that is not solid, e.g. a gradient or an image."""
        paints: Value | None = self.raw.get(key)
        if not isinstance(paints, list):
            return None
        for paint in paints:
            if isinstance(paint, dict) and paint.get("visible") is not False:
                kind: Value | None = paint.get("type")
                if isinstance(kind, str) and kind != "SOLID":
                    return kind
        return None

    @property
    def has_fill_list(self) -> bool:
        return isinstance(self.raw.get("fillPaints"), list)

    @property
    def axis(self) -> Axis | None:
        mode: str | None = self.text(key="stackMode")
        if mode == "HORIZONTAL":
            return Axis.ROW
        if mode == "VERTICAL":
            return Axis.COLUMN
        return None

    @property
    def padding(self) -> Padding:
        return Padding(
            start=self.number(key="stackHorizontalPadding", default=0.0),
            top=self.number(key="stackVerticalPadding", default=0.0),
            end=self.number(key="stackPaddingRight", default=0.0),
            bottom=self.number(key="stackPaddingBottom", default=0.0),
        )

    @property
    def font_weight(self) -> int | None:
        font: Value | None = self.raw.get("fontName")
        if not isinstance(font, dict):
            return None
        style: Value | None = font.get("style")
        if not isinstance(style, str):
            return None
        key: str = style.lower().replace(" ", "").replace("-", "").replace("italic", "")
        return FONT_WEIGHTS.get(key or "regular")

    @property
    def italic(self) -> bool:
        font: Value | None = self.raw.get("fontName")
        style: Value | None = font.get("style") if isinstance(font, dict) else None
        return isinstance(style, str) and "italic" in style.lower()

    @property
    def is_component_set(self) -> bool:
        return self.raw.get("isStateGroup") is True

    def variant(self) -> dict[str, str]:
        """The variant properties of a component in a component set, from its name, e.g. `kind=mic, state=on`."""
        result: dict[str, str] = {}
        for part in self.name.split(","):
            if "=" in part:
                key, value = part.split("=", 1)
                result[key.strip()] = value.strip()
        return result


def _guid(value: Value | None) -> tuple[int, int] | None:
    if not isinstance(value, dict):
        return None
    session: Value | None = value.get("sessionID")
    local: Value | None = value.get("localID")
    if isinstance(session, int) and isinstance(local, int):
        return session, local
    return None


def build_tree(message: dict[str, Value]) -> Node:
    """Gives the document node. The children of each node are in the order of the layer panel, the lowest first."""
    changes: Value | None = message.get("nodeChanges")
    if not isinstance(changes, list):
        raise ValueError("the file has no layers")
    nodes: dict[tuple[int, int], Node] = {}
    for change in changes:
        if not isinstance(change, dict) or change.get("phase") == "REMOVED":
            continue
        guid: tuple[int, int] | None = _guid(value=change.get("guid"))
        if guid is None:
            continue
        parent_index: Value | None = change.get("parentIndex")
        parent: tuple[int, int] | None = None
        position: str = ""
        if isinstance(parent_index, dict):
            parent = _guid(value=parent_index.get("guid"))
            place: Value | None = parent_index.get("position")
            position = place if isinstance(place, str) else ""
        kind: Value | None = change.get("type")
        name: Value | None = change.get("name")
        nodes[guid] = Node(
            guid=guid,
            parent=parent,
            position=position,
            type=kind if isinstance(kind, str) else "",
            name=name if isinstance(name, str) else "",
            raw=change,
        )
    root: Node | None = None
    for node in nodes.values():
        if node.parent is None:
            if node.type == "DOCUMENT":
                root = node
            continue
        parent_node: Node | None = nodes.get(node.parent)
        if parent_node is not None:
            parent_node.children.append(node)
    for node in nodes.values():
        node.children.sort(key=lambda child: child.position)
    if root is None:
        raise ValueError("the file has no document layer")
    return root
