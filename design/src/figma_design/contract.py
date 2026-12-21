"""The layers that the app needs in the Figma file, and the token that the app reads from each of them.

An address is a path of layer names from a page, separated by SEPARATOR,
e.g. `Components > ControlButton[kind=mic, state=active] > label`. A layer name can contain a slash.
The part in brackets selects a variant of a component set by its properties.
"""

from dataclasses import dataclass
from enum import Enum


class Prop(Enum):
    FILL = "fill"
    STROKE = "stroke"
    STROKE_WIDTH = "stroke width"
    RADIUS = "corner radius"
    WIDTH = "width"
    HEIGHT = "height"
    GAP = "auto layout gap"
    PAD_START = "left padding"
    PAD_TOP = "top padding"
    PAD_END = "right padding"
    PAD_BOTTOM = "bottom padding"
    FONT_SIZE = "font size"
    FONT_WEIGHT = "font weight"
    LINE_HEIGHT = "line height"
    ITALIC = "italic font"
    OPACITY = "layer opacity"
    AXIS = "auto layout direction"
    HUG_WIDTH = "hug width"
    MAX_WIDTH = "max width"
    ICON_COLOR = "fill of the icon vector"
    INSET_START = "distance from the left edge of the screen"
    INSET_TOP = "distance from the top edge of the screen"
    INSET_END = "distance from the right edge of the screen"
    INSET_BOTTOM = "distance from the top of the NavBar of the screen"
    INSET_BOTTOM_EDGE = "distance from the bottom edge of the screen"
    Y_FRACTION = "height above the bottom, as a part of the parent height"


class TokenType(Enum):
    COLOR = "color"
    DIMENSION = "dimension"
    NUMBER = "number"
    FONT_WEIGHT = "fontWeight"
    BOOLEAN = "boolean"
    AXIS = "axis"


TOKEN_TYPES: dict[Prop, TokenType] = {
    Prop.FILL: TokenType.COLOR,
    Prop.STROKE: TokenType.COLOR,
    Prop.ICON_COLOR: TokenType.COLOR,
    Prop.FONT_WEIGHT: TokenType.FONT_WEIGHT,
    Prop.ITALIC: TokenType.BOOLEAN,
    Prop.HUG_WIDTH: TokenType.BOOLEAN,
    Prop.AXIS: TokenType.AXIS,
    Prop.OPACITY: TokenType.NUMBER,
    Prop.Y_FRACTION: TokenType.NUMBER,
}


@dataclass(frozen=True)
class Rule:
    token: str
    address: str
    prop: Prop
    use: str
    # A colour that must be a visible solid fill: without it the part would be invisible.
    required: bool = False


SEPARATOR: str = " > "
PAGE_TOKENS: str = "Tokens"
PAGE_COMPONENTS: str = "Components"
PAGE_SCREENS: str = "Screens"

THEME_COLORS: list[str] = [
    "primary", "onPrimary", "primaryContainer", "onPrimaryContainer", "background", "onBackground", "surface",
    "onSurface", "surfaceVariant", "onSurfaceVariant", "outline", "error", "onError", "positive", "caution",
    "active", "onSignal", "agentIdle", "agentWorking", "agentStopped", "agentOther",
]
SPACINGS: list[str] = ["xs", "s", "m", "l", "xl"]
RADII: list[str] = ["s", "m", "l"]
TEXT_STYLES: list[str] = [
    "titleLarge", "titleMedium", "bodyLarge", "bodyMedium", "bodySmall", "labelLarge", "labelMedium", "labelSmall",
]
TONES: list[str] = ["green", "lime", "red", "orange", "blue", "gray", "dark"]
FLAME_COLORS: list[str] = ["edge", "middle", "core"]
BUTTON_STATES: dict[str, list[str]] = {
    "connection": ["active", "inactive", "connecting"],
    "mic": ["active", "inactive"],
    "voice": ["active", "inactive"],
}
BUBBLE_KINDS: list[str] = ["spoken", "typed", "reply", "notice"]
STATUS_LINES: list[str] = ["agent", "action", "error"]

# The component sets and their variant properties: each combination must exist.
COMPONENT_SETS: dict[str, list[dict[str, str]]] = {
    "ControlButton": [{"kind": kind, "state": state} for kind, states in BUTTON_STATES.items() for state in states],
    "DeviceItem": [{"chosen": chosen, "inUse": in_use} for chosen in ("true", "false") for in_use in ("true", "false")],
    "Bubble": [{"kind": kind} for kind in BUBBLE_KINDS],
    "SendButton": [{"state": state} for state in ("enabled", "disabled")],
    "NavItem": [{"selected": selected} for selected in ("true", "false")],
    "Background": [{"tone": tone} for tone in TONES],
}
COMPONENTS: list[str] = ["DevicePanel", "ConversationPanel", "CommandField", "StatusArea", "NavBar", "NavRail", "Flames"]
SCREEN: str = "screen/Conversation"
SCREEN_PARTS: list[str] = ["slot/background", "Content", "NavBar"]
CONTENT_PARTS: list[str] = ["StatusArea", "ButtonRow", "DeviceRow", "ConversationPanel", "CommandBar"]
LANDSCAPE_SCREEN: str = "screen/ConversationLandscape"
LANDSCAPE_SCREEN_PARTS: list[str] = ["slot/background", "Content", "NavRail"]
LANDSCAPE_CONTENT_PARTS: list[str] = ["MainColumn", "DeviceColumn", "ButtonColumn"]

# Each screen with the parts that it can have, and the parts that its layer Content can have.
SCREENS: dict[str, tuple[list[str], list[str]]] = {
    SCREEN: (SCREEN_PARTS, CONTENT_PARTS),
    LANDSCAPE_SCREEN: (LANDSCAPE_SCREEN_PARTS, LANDSCAPE_CONTENT_PARTS),
}


def variant(name: str, values: dict[str, str]) -> str:
    return f"{PAGE_COMPONENTS} > {name}[" + ", ".join(f"{key}={value}" for key, value in values.items()) + "]"


def _text(token: str, address: str, use: str, color: bool = True) -> list[Rule]:
    rules: list[Rule] = [
        Rule(token=f"{token}.size", address=address, prop=Prop.FONT_SIZE, use=f"the text size of {use}"),
        Rule(token=f"{token}.weight", address=address, prop=Prop.FONT_WEIGHT, use=f"the font weight of {use}"),
    ]
    if color:
        rules.append(Rule(token=f"{token}.color", address=address, prop=Prop.FILL, use=f"the text colour of {use}"))
    return rules


def _box(token: str, address: str, use: str, props: list[Prop]) -> list[Rule]:
    names: dict[Prop, str] = {
        Prop.FILL: "fill", Prop.STROKE: "stroke", Prop.STROKE_WIDTH: "strokeWidth", Prop.RADIUS: "radius",
        Prop.WIDTH: "width", Prop.HEIGHT: "height", Prop.GAP: "gap", Prop.PAD_START: "paddingStart",
        Prop.PAD_TOP: "paddingTop", Prop.PAD_END: "paddingEnd", Prop.PAD_BOTTOM: "paddingBottom",
        Prop.AXIS: "axis", Prop.HUG_WIDTH: "hugWidth", Prop.MAX_WIDTH: "maxWidth", Prop.ICON_COLOR: "iconColor",
        Prop.OPACITY: "opacity",
    }
    return [Rule(token=f"{token}.{names[prop]}", address=address, prop=prop, use=f"the {prop.value} of {use}") for prop in props]


PADDING: list[Prop] = [Prop.PAD_START, Prop.PAD_TOP, Prop.PAD_END, Prop.PAD_BOTTOM]


def required_layers() -> list[tuple[str, str]]:
    """The layers that the app needs and from which it reads no token: each address with its use."""
    screen: str = f"{PAGE_SCREENS} > {SCREEN}"
    result: list[tuple[str, str]] = [
        (f"{screen} > NavBar", "the bar of the views: the animated background ends at its top"),
        (f"{screen} > Content > StatusArea", "the status area of the view"),
        (f"{screen} > Content > ConversationPanel", "the frame of the conversation"),
    ]
    landscape: str = f"{PAGE_SCREENS} > {LANDSCAPE_SCREEN}"
    result += [
        (f"{landscape} > NavRail", "the bar of the views in landscape"),
        (f"{landscape} > Content > MainColumn > StatusArea", "the status area of the view in landscape"),
        (f"{landscape} > Content > MainColumn > ConversationPanel", "the frame of the conversation in landscape"),
        (f"{landscape} > Content > MainColumn > CommandBar", "the command field and the button Send in landscape"),
    ]
    for kind in ("mic", "voice"):
        for state in BUTTON_STATES[kind]:
            result.append((variant(name="ControlButton", values={"kind": kind, "state": state}) + " > icon",
                           f"the icon of the button {kind}"))
    return result


def rules() -> list[Rule]:
    """Each token of `tokens.json`, with the layer and the property that give its value."""
    result: list[Rule] = []
    for name in THEME_COLORS:
        result.append(Rule(token=f"color.{name}", address=f"{PAGE_TOKENS} > color/{name}", prop=Prop.FILL,
                           use=f"the theme colour {name}", required=True))
    for name in SPACINGS:
        result.append(Rule(token=f"spacing.{name}", address=f"{PAGE_TOKENS} > spacing/{name}", prop=Prop.WIDTH,
                           use=f"the spacing {name}"))
    for name in RADII:
        result.append(Rule(token=f"radius.{name}", address=f"{PAGE_TOKENS} > radius/{name}", prop=Prop.RADIUS,
                           use=f"the corner radius {name}"))
    for name in TEXT_STYLES:
        result += _text(token=f"text.{name}", address=f"{PAGE_TOKENS} > text/{name}", use=f"the text style {name}", color=False)
    result.append(Rule(token="opacity.disabled", address=f"{PAGE_TOKENS} > opacity/disabled", prop=Prop.OPACITY,
                       use="a part that the user cannot use now"))

    first_button: str = variant(name="ControlButton", values={"kind": "connection", "state": "active"})
    result += _box(token="controlButton", address=first_button, use="the buttons Connection, Mic and Voice",
                   props=[Prop.HEIGHT, Prop.RADIUS, Prop.STROKE_WIDTH, Prop.GAP, Prop.PAD_START, Prop.PAD_END])
    mic_button: str = variant(name="ControlButton", values={"kind": "mic", "state": "active"})
    result.append(Rule(token="controlButton.iconSize", address=f"{mic_button} > icon", prop=Prop.WIDTH,
                       use="the icon size of the buttons Connection, Mic and Voice"))
    result += _text(token="controlButton.label", address=f"{first_button} > label",
                    use="the labels of the buttons Connection, Mic and Voice", color=False)
    for kind, states in BUTTON_STATES.items():
        for state in states:
            address: str = variant(name="ControlButton", values={"kind": kind, "state": state})
            use: str = f"the button {kind} in the state {state}"
            result += _box(token=f"controlButton.{kind}.{state}", address=address, use=use, props=[Prop.FILL, Prop.STROKE])
            result.append(Rule(token=f"controlButton.{kind}.{state}.content", address=f"{address} > label", prop=Prop.FILL,
                               use=f"the colour of the text and the icon of {use}"))

    panel: str = f"{PAGE_COMPONENTS} > DevicePanel"
    result += _box(token="devicePanel", address=panel, use="the device lists",
                   props=[Prop.FILL, Prop.STROKE, Prop.STROKE_WIDTH, Prop.RADIUS, Prop.GAP] + PADDING)
    result += _text(token="devicePanel.title", address=f"{panel} > title", use="the titles Input and Output")
    plain_item: str = variant(name="DeviceItem", values={"chosen": "false", "inUse": "false"})
    result += _box(token="deviceItem", address=plain_item, use="a device in a list",
                   props=[Prop.HEIGHT, Prop.RADIUS, Prop.PAD_START, Prop.PAD_END])
    result.append(Rule(token="deviceItem.label.size", address=f"{plain_item} > label", prop=Prop.FONT_SIZE,
                       use="the text size of a device name"))
    result += _text(token="deviceItem.note", address=f"{plain_item} > note", use="the note \"no voice link\" of a device")
    for chosen in ("true", "false"):
        for in_use in ("true", "false"):
            address = variant(name="DeviceItem", values={"chosen": chosen, "inUse": in_use})
            key: str = ("chosen" if chosen == "true" else "other") + ("InUse" if in_use == "true" else "")
            use = f"a device with chosen={chosen} and inUse={in_use}"
            result.append(Rule(token=f"deviceItem.{key}.fill", address=address, prop=Prop.FILL, use=f"the fill of {use}"))
            result.append(Rule(token=f"deviceItem.{key}.label.color", address=f"{address} > label", prop=Prop.FILL,
                               use=f"the name colour of {use}"))
            result.append(Rule(token=f"deviceItem.{key}.label.weight", address=f"{address} > label", prop=Prop.FONT_WEIGHT,
                               use=f"the name weight of {use}"))

    conversation: str = f"{PAGE_COMPONENTS} > ConversationPanel"
    result += _box(token="conversationPanel", address=conversation, use="the frame of the conversation",
                   props=[Prop.FILL, Prop.STROKE, Prop.STROKE_WIDTH, Prop.RADIUS, Prop.GAP] + PADDING)
    for kind in BUBBLE_KINDS:
        address = variant(name="Bubble", values={"kind": kind})
        use = f"a {kind} entry"
        result += _box(token=f"bubble.{kind}", address=address, use=use,
                       props=[Prop.FILL, Prop.RADIUS, Prop.HUG_WIDTH, Prop.MAX_WIDTH] + PADDING)
        result += _text(token=f"bubble.{kind}.header", address=f"{address} > body > header", use=f"the header of {use}")
        result += _text(token=f"bubble.{kind}.text", address=f"{address} > body > text", use=f"the text of {use}")
    reply_actions: str = variant(name="Bubble", values={"kind": "reply"}) + " > actions"
    result += _box(token="bubble.actions", address=reply_actions, use="the icons Copy and Replay of an entry",
                   props=[Prop.AXIS, Prop.GAP, Prop.ICON_COLOR])
    result.append(Rule(token="bubble.actions.buttonSize", address=f"{reply_actions} > copy", prop=Prop.WIDTH,
                       use="the touch size of the icons Copy and Replay"))
    result.append(Rule(token="bubble.actions.iconSize", address=f"{reply_actions} > copy > glyph", prop=Prop.WIDTH,
                       use="the size of the icons Copy and Replay"))

    field: str = f"{PAGE_COMPONENTS} > CommandField"
    result += _box(token="commandField", address=field, use="the command field",
                   props=[Prop.FILL, Prop.STROKE, Prop.STROKE_WIDTH, Prop.RADIUS, Prop.HEIGHT] + PADDING)
    result += _text(token="commandField.placeholder", address=f"{field} > placeholder", use="the hint of the command field")
    for state in ("enabled", "disabled"):
        address = variant(name="SendButton", values={"state": state})
        result += _box(token=f"sendButton.{state}", address=address, use=f"the button Send when {state}",
                       props=[Prop.FILL, Prop.ICON_COLOR])
    enabled_send: str = variant(name="SendButton", values={"state": "enabled"})
    result += _box(token="sendButton", address=enabled_send, use="the button Send", props=[Prop.WIDTH])
    result.append(Rule(token="sendButton.iconSize", address=f"{enabled_send} > icon", prop=Prop.WIDTH,
                       use="the icon size of the button Send"))

    status: str = f"{PAGE_COMPONENTS} > StatusArea"
    for line in STATUS_LINES:
        line_address: str = f"{status} > lines > {line}"
        result += _text(token=f"status.{line}", address=line_address, use=f"the status line {line}")
        result.append(Rule(token=f"status.{line}.lineHeight", address=line_address, prop=Prop.LINE_HEIGHT,
                           use=f"the line height of the status line {line}"))
        result.append(Rule(token=f"status.{line}.italic", address=line_address, prop=Prop.ITALIC,
                           use=f"the italic font of the status line {line}"))

    bar: str = f"{PAGE_COMPONENTS} > NavBar"
    result += _box(token="navBar", address=bar, use="the bar of the views", props=[Prop.FILL])
    rail: str = f"{PAGE_COMPONENTS} > NavRail"
    result += _box(token="navRail", address=rail, use="the bar of the views in landscape", props=[Prop.FILL, Prop.WIDTH])
    for selected in ("true", "false"):
        address = variant(name="NavItem", values={"selected": selected})
        key = "selected" if selected == "true" else "unselected"
        use = f"a {key} view in the bar"
        result += _box(token=f"navItem.{key}.indicator", address=f"{address} > indicator", use=f"the mark of {use}", props=[Prop.FILL])
        result += _box(token=f"navItem.{key}", address=f"{address} > indicator > icon", use=f"the icon of {use}", props=[Prop.ICON_COLOR])
        result += _text(token=f"navItem.{key}.label", address=f"{address} > label", use=f"the label of {use}")

    for tone in TONES:
        result.append(Rule(token=f"background.tone.{tone}", address=variant(name="Background", values={"tone": tone}),
                           prop=Prop.FILL, use=f"the background colour of the state tone {tone}", required=True))
    flames: str = f"{PAGE_COMPONENTS} > Flames"
    for part in FLAME_COLORS:
        result.append(Rule(token=f"background.flame.{part}", address=f"{flames} > flame/{part}", prop=Prop.FILL,
                           use=f"the {part} colour of a flame", required=True))
    result.append(Rule(token="background.flame.baseline", address=f"{flames} > flame/baseline", prop=Prop.Y_FRACTION,
                       use="the line on which the flames stand"))

    screen: str = f"{PAGE_SCREENS} > {SCREEN}"
    content: str = f"{screen} > Content"
    result += _box(token="screen.conversation", address=content, use="the view Conversation", props=[Prop.GAP] + PADDING)
    for part in ("ButtonRow", "DeviceRow", "CommandBar"):
        result.append(Rule(token=f"screen.conversation.{part[0].lower() + part[1:]}Gap", address=f"{content} > {part}",
                           prop=Prop.GAP, use=f"the gap between the parts of {part}"))
    slot: str = f"{screen} > slot/background"
    for prop, side in ((Prop.INSET_START, "start"), (Prop.INSET_TOP, "top"), (Prop.INSET_END, "end"), (Prop.INSET_BOTTOM, "bottom")):
        result.append(Rule(token=f"screen.conversation.background.{side}", address=slot, prop=prop,
                           use="the area of the animated background (colour, circle and flames)"))

    landscape: str = f"{PAGE_SCREENS} > {LANDSCAPE_SCREEN}"
    landscape_content: str = f"{landscape} > Content"
    result += _box(token="screen.landscape", address=landscape_content, use="the view Conversation in landscape",
                   props=[Prop.GAP] + PADDING)
    result += _box(token="screen.landscape.mainColumn", address=f"{landscape_content} > MainColumn",
                   use="the column of the status and the conversation in landscape", props=[Prop.GAP])
    result += _box(token="screen.landscape.deviceColumn", address=f"{landscape_content} > DeviceColumn",
                   use="the column of the device lists in landscape", props=[Prop.GAP, Prop.WIDTH])
    result += _box(token="screen.landscape.buttonColumn", address=f"{landscape_content} > ButtonColumn",
                   use="the column of the buttons Connection, Mic and Voice in landscape", props=[Prop.GAP, Prop.WIDTH])
    landscape_slot: str = f"{landscape} > slot/background"
    for prop, side in ((Prop.INSET_START, "start"), (Prop.INSET_TOP, "top"), (Prop.INSET_END, "end"),
                       (Prop.INSET_BOTTOM_EDGE, "bottom")):
        result.append(Rule(token=f"screen.landscape.background.{side}", address=landscape_slot, prop=prop,
                           use="the area of the animated background in landscape"))
    return result
