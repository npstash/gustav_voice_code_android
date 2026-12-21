"""Reads the Figma file, checks that it has each layer that the app needs, and gives the design tokens."""

from dataclasses import dataclass, field

from figma_design.contract import (
    COMPONENT_SETS,
    COMPONENTS,
    PAGE_COMPONENTS,
    PAGE_SCREENS,
    PAGE_TOKENS,
    SCREENS,
    SEPARATOR,
    TOKEN_TYPES,
    Prop,
    Rule,
    TokenType,
    required_layers,
    rules,
)
from figma_design.kiwi import Value
from figma_design.tree import Axis, Color, Node

TOKEN_GROUPS: tuple[str, ...] = ("color/", "spacing/", "radius/", "text/", "opacity/")
CONTAINER_TYPES: tuple[str, ...] = ("FRAME", "SECTION", "GROUP")
VECTOR_TYPES: tuple[str, ...] = (
    "VECTOR", "BOOLEAN_OPERATION", "STAR", "LINE", "ELLIPSE", "REGULAR_POLYGON", "RECTANGLE", "ROUNDED_RECTANGLE",
)
# The flames stand on a line between the bottom and this part of the height: they reach up and down by its height.
BASELINE_MAX: float = 0.5

TokenValue = str | float | int | bool


@dataclass
class ImportResult:
    tokens: dict[str, Value] = field(default_factory=dict)
    errors: list[str] = field(default_factory=list)
    warnings: list[str] = field(default_factory=list)


class _Missing(Exception):
    pass


def _find_component(node: Node, name: str) -> Node | None:
    """A layer of this name on a page, also inside a section or a frame that is no component."""
    for child in node.children:
        if child.name == name:
            return child
    for child in node.children:
        if child.type in CONTAINER_TYPES and not child.is_component_set and child.type != "SYMBOL":
            found: Node | None = _find_component(node=child, name=name)
            if found is not None:
                return found
    return None


def _parse_segment(segment: str) -> tuple[str, dict[str, str] | None]:
    if not segment.endswith("]") or "[" not in segment:
        return segment, None
    name, selection = segment[:-1].split("[", 1)
    values: dict[str, str] = {}
    for part in selection.split(","):
        key, value = part.split("=", 1)
        values[key.strip()] = value.strip()
    return name, values


def resolve(document: Node, address: str) -> list[Node]:
    """Gives the chain of layers from the page to the layer of the address."""
    segments: list[str] = address.split(SEPARATOR)
    page: Node | None = document.child(name=segments[0])
    if page is None:
        raise _Missing(f"the page {segments[0]}")
    chain: list[Node] = [page]
    for position, segment in enumerate(segments[1:]):
        name, selection = _parse_segment(segment=segment)
        current: Node = chain[-1]
        found: Node | None = _find_component(node=current, name=name) if position == 0 else current.child(name=name)
        if found is None:
            raise _Missing(f"the layer {name} in {SEPARATOR.join(segments[:position + 1])}")
        if selection is not None:
            if not found.is_component_set:
                raise _Missing(f"{name} as a component set (it is a layer of the type {found.type})")
            match: Node | None = next((child for child in found.children if child.variant() == selection), None)
            if match is None:
                raise _Missing(f"the variant {segment} in the component set {name}")
            found = match
        chain.append(found)
    return chain


def _color(node: Node, key: str, required: bool) -> Color:
    other: str | None = node.other_paint(key=key)
    if other is not None:
        raise _Missing(f"a solid {'fill' if key == 'fillPaints' else 'stroke'} on {node.name} (it has the paint {other})")
    color: Color | None = node.paint(key=key)
    if color is None:
        if required:
            raise _Missing(f"a visible solid {'fill' if key == 'fillPaints' else 'stroke'} on {node.name}")
        return Color(red=0.0, green=0.0, blue=0.0, alpha=0.0)
    return color


def _auto_layout(node: Node) -> Axis:
    axis: Axis | None = node.axis
    if axis is None:
        raise _Missing(f"auto layout on {node.name}")
    return axis


def _text_node(node: Node) -> Node:
    if node.type != "TEXT":
        raise _Missing(f"a text layer {node.name} (it is a layer of the type {node.type})")
    return node


def _offset_in(chain: list[Node], ancestor: int) -> tuple[float, float]:
    x: float = 0.0
    y: float = 0.0
    for node in chain[ancestor + 1:]:
        dx, dy = node.offset
        x += dx
        y += dy
    return x, y


def _round(value: float) -> float:
    rounded: float = round(value, 2)
    return 0.0 if rounded == 0 else rounded


def value_of(chain: list[Node], prop: Prop, required: bool = False) -> TokenValue:
    node: Node = chain[-1]
    if prop == Prop.FILL:
        return _color(node=node, key="fillPaints", required=required or node.type == "TEXT").hex()
    if prop == Prop.STROKE:
        return _color(node=node, key="strokePaints", required=False).hex()
    if prop == Prop.STROKE_WIDTH:
        return _round(node.number(key="strokeWeight", default=0.0) if node.paint(key="strokePaints") else 0.0)
    if prop == Prop.RADIUS:
        return _round(node.number(key="cornerRadius", default=0.0))
    if prop == Prop.WIDTH:
        return _round(node.size[0])
    if prop == Prop.HEIGHT:
        return _round(node.size[1])
    if prop == Prop.GAP:
        _auto_layout(node=node)
        return _round(node.number(key="stackSpacing", default=0.0))
    if prop in (Prop.PAD_START, Prop.PAD_TOP, Prop.PAD_END, Prop.PAD_BOTTOM):
        _auto_layout(node=node)
        padding = node.padding
        return _round({Prop.PAD_START: padding.start, Prop.PAD_TOP: padding.top, Prop.PAD_END: padding.end}.get(prop, padding.bottom))
    if prop == Prop.FONT_SIZE:
        return _round(_text_node(node=node).number(key="fontSize", default=0.0))
    if prop == Prop.FONT_WEIGHT:
        weight: int | None = _text_node(node=node).font_weight
        if weight is None:
            raise _Missing(f"a font style with a known weight on {node.name}")
        return weight
    if prop == Prop.LINE_HEIGHT:
        line: Value | None = _text_node(node=node).raw.get("lineHeight")
        if isinstance(line, dict):
            amount: Value | None = line.get("value")
            if line.get("units") == "PIXELS" and isinstance(amount, (int, float)) and amount > 0:
                return _round(float(amount))
        raise _Missing(f"a line height in px on {node.name} (not Auto and not a percentage)")
    if prop == Prop.ITALIC:
        return _text_node(node=node).italic
    if prop == Prop.OPACITY:
        return _round(node.number(key="opacity", default=1.0))
    if prop == Prop.AXIS:
        return _auto_layout(node=node).value
    if prop == Prop.HUG_WIDTH:
        axis: Axis = _auto_layout(node=node)
        # Figma leaves out a value that is its default: hug on the main axis, fixed on the other axis.
        if axis == Axis.ROW:
            primary: str | None = node.text(key="stackPrimarySizing")
            return primary is None or primary.startswith("RESIZE_TO_FIT")
        counter: str | None = node.text(key="stackCounterSizing")
        return counter is not None and counter.startswith("RESIZE_TO_FIT")
    if prop == Prop.MAX_WIDTH:
        limit: Value | None = node.raw.get("maxSize")
        inner: Value | None = limit.get("value") if isinstance(limit, dict) else None
        max_x: Value | None = inner.get("x") if isinstance(inner, dict) else None
        if isinstance(max_x, (int, float)) and not isinstance(max_x, bool) and max_x > 0:
            return _round(float(max_x))
        if value_of(chain=chain, prop=Prop.HUG_WIDTH) is True:
            raise _Missing(f"a max width on {node.name}, which hugs its width")
        return _round(node.size[0])
    if prop == Prop.ICON_COLOR:
        return _icon_color(node=node).hex()
    if prop in (Prop.INSET_START, Prop.INSET_TOP, Prop.INSET_END, Prop.INSET_BOTTOM, Prop.INSET_BOTTOM_EDGE):
        screen: Node = chain[1]
        x, y = _offset_in(chain=chain, ancestor=1)
        width, height = node.size
        screen_width, screen_height = screen.size
        bottom: float = screen_height
        if prop == Prop.INSET_BOTTOM:
            bar: Node | None = screen.child(name="NavBar")
            if bar is None:
                raise _Missing(f"the layer NavBar in {screen.name}")
            bottom = bar.offset[1]
        inset: float = _round({
            Prop.INSET_START: x,
            Prop.INSET_TOP: y,
            Prop.INSET_END: screen_width - x - width,
        }.get(prop, bottom - y - height))
        if inset < 0:
            place: str = "above NavBar" if prop == Prop.INSET_BOTTOM else "inside its edges"
            raise _Missing(f"{node.name} inside {screen.name} and {place} (it is {-inset} outside)")
        return inset
    if prop == Prop.Y_FRACTION:
        parent_height: float = chain[-2].size[1]
        if parent_height <= 0:
            raise _Missing(f"a height on {chain[-2].name}")
        _, top = node.offset
        fraction: float = round((parent_height - top - node.size[1] / 2.0) / parent_height, 3)
        if not 0 < fraction <= BASELINE_MAX:
            raise _Missing(f"{node.name} between the bottom and the middle of {chain[-2].name} (it is at {fraction} of the height)")
        return fraction
    raise ValueError(f"no reader for {prop}")


def _icon_color(node: Node) -> Color:
    for child in node.children:
        if child.type in VECTOR_TYPES and child.visible:
            color: Color | None = child.paint(key="fillPaints") or child.paint(key="strokePaints")
            if color is not None:
                return color
        if child.children:
            try:
                return _icon_color(node=child)
            except _Missing:
                pass
    raise _Missing(f"a vector with a fill in {node.name}")


def _put(tokens: dict[str, Value], path: str, token_type: TokenType, value: TokenValue) -> None:
    parts: list[str] = path.split(".")
    group: dict[str, Value] = tokens
    for part in parts[:-1]:
        child: Value | None = group.get(part)
        if not isinstance(child, dict):
            child = {}
            group[part] = child
        group = child
    if isinstance(value, float) and token_type == TokenType.DIMENSION:
        number: str = f"{value:.2f}".rstrip("0").rstrip(".") or "0"
        group[parts[-1]] = {"$type": token_type.value, "$value": f"{number}px"}
    else:
        group[parts[-1]] = {"$type": token_type.value, "$value": value}


def _token_type(prop: Prop) -> TokenType:
    return TOKEN_TYPES.get(prop, TokenType.DIMENSION)


def _warnings(document: Node) -> list[str]:
    result: list[str] = []
    expected_tokens: set[str] = {rule.address.split(SEPARATOR)[1] for rule in rules() if rule.address.startswith(PAGE_TOKENS + SEPARATOR)}
    pages: set[str] = {PAGE_TOKENS, PAGE_COMPONENTS, PAGE_SCREENS, "Internal Only Canvas"}
    for page in document.children:
        if page.name not in pages:
            result.append(f"The page {page.name} is not read by the app.")
    tokens_page: Node | None = document.child(name=PAGE_TOKENS)
    if tokens_page is not None:
        for node in _descendants(node=tokens_page):
            if node.name.startswith(TOKEN_GROUPS) and node.name not in expected_tokens:
                result.append(f"The token layer {PAGE_TOKENS}{SEPARATOR}{node.name} is not read by the app.")
    components_page: Node | None = document.child(name=PAGE_COMPONENTS)
    if components_page is not None:
        for node in _descendants(node=components_page):
            if node.is_component_set:
                expected: list[dict[str, str]] | None = COMPONENT_SETS.get(node.name)
                if expected is None:
                    result.append(f"The component set {node.name} is not read by the app.")
                    continue
                for child in node.children:
                    if child.variant() not in expected:
                        result.append(f"The variant {child.name} of {node.name} is not read by the app.")
            elif node.type == "SYMBOL" and node.name not in COMPONENTS and not node.variant():
                result.append(f"The component {node.name} is not read by the app.")
    screens_page: Node | None = document.child(name=PAGE_SCREENS)
    if screens_page is not None:
        for node in screens_page.children:
            known: tuple[list[str], list[str]] | None = SCREENS.get(node.name)
            if known is None:
                result.append(f"The layer {PAGE_SCREENS}{SEPARATOR}{node.name} is not read by the app.")
                continue
            screen_parts, content_parts = known
            for part in node.children:
                if part.name not in screen_parts:
                    result.append(f"The layer {node.name}{SEPARATOR}{part.name} is not read by the app.")
                elif part.name == "Content":
                    for piece in part.children:
                        if piece.name not in content_parts:
                            result.append(f"The layer {node.name}{SEPARATOR}Content{SEPARATOR}{piece.name} is not read by the app.")
    return result


def _descendants(node: Node) -> list[Node]:
    result: list[Node] = []
    for child in node.children:
        result.append(child)
        if not child.is_component_set and child.type != "SYMBOL":
            result += _descendants(node=child)
        else:
            result += [grandchild for grandchild in child.children if child.is_component_set]
    return result


def import_design(document: Node) -> ImportResult:
    """Reads each token of the contract. Each layer that is not there gives an error."""
    result: ImportResult = ImportResult()
    rule: Rule
    for rule in rules():
        try:
            chain: list[Node] = resolve(document=document, address=rule.address)
            value: TokenValue = value_of(chain=chain, prop=rule.prop, required=rule.required)
        except _Missing as missing:
            result.errors.append(
                f"Missing {missing}. The app reads the {rule.prop.value} of {rule.address} for {rule.use}.",
            )
            continue
        _put(tokens=result.tokens, path=rule.token, token_type=_token_type(prop=rule.prop), value=value)
    for address, use in required_layers():
        try:
            resolve(document=document, address=address)
        except _Missing as missing:
            result.errors.append(f"Missing {missing}. The app needs {address} for {use}.")
    result.warnings = _warnings(document=document)
    return result
