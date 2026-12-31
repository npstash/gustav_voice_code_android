"""The layers that the app needs in the Figma file, and the token that the app reads from each of them.

An address is a path of layer names from a page, separated by SEPARATOR,
e.g. `Components > RoundButton[circle=white] > icon`. A layer name can contain a slash.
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
    CIRCLE_COLOR = "colour of the first stop of the radial gradient"
    CIRCLE_CORE = "position of the first stop of the radial gradient"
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
    Prop.CIRCLE_COLOR: TokenType.COLOR,
    Prop.CIRCLE_CORE: TokenType.NUMBER,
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
    # A colour that must be a visible solid fill, or a height that must be more than 0.
    required: bool = False


SEPARATOR: str = " > "
PAGE_TOKENS: str = "Tokens"
PAGE_COMPONENTS: str = "Components"
PAGE_SCREENS: str = "Screens"

THEME_COLORS: list[str] = [
    "primary", "onPrimary", "primaryContainer", "onPrimaryContainer", "background", "onBackground", "surface",
    "onSurface", "surfaceVariant", "onSurfaceVariant", "outline", "error", "onError", "caution",
    "agentIdle", "agentWorking", "agentStopped", "agentOther",
]
SPACINGS: list[str] = ["xs", "s", "m", "l", "xl"]
RADII: list[str] = ["s", "m", "l"]
TEXT_STYLES: list[str] = [
    "titleLarge", "titleMedium", "bodyLarge", "bodyMedium", "bodySmall", "labelLarge", "labelMedium", "labelSmall",
]
TONES: list[str] = ["green", "lime", "red", "orange", "blue", "gray", "dark"]
FLAME_COLORS: list[str] = ["edge", "middle", "core"]
CIRCLES: list[str] = ["white", "blue", "red", "green"]
BUBBLE_KINDS: list[str] = ["spoken", "typed", "reply", "notice"]
FIELD_STATES: list[str] = ["empty", "text"]

# The component sets and their variant properties: each combination must exist.
COMPONENT_SETS: dict[str, list[dict[str, str]]] = {
    "RoundButton": [{"circle": circle} for circle in CIRCLES],
    "DeviceItem": [{"chosen": chosen, "inUse": in_use} for chosen in ("true", "false") for in_use in ("true", "false")],
    "Bubble": [{"kind": kind} for kind in BUBBLE_KINDS],
    "CommandField": [{"state": state} for state in FIELD_STATES],
    "Background": [{"tone": tone} for tone in TONES],
}
COMPONENTS: list[str] = [
    "DevicePanel", "Popup", "ConversationPanel", "EntryActions", "StatusArea", "WorkStatus", "CloseBar", "Flames",
]
PORTRAIT_SCREEN: str = "screen/Conversation"
DEVICES_SCREEN: str = "screen/ConversationDevices"
LANDSCAPE_SCREEN: str = "screen/ConversationLandscape"
CAR_SCREEN: str = "screen/ConversationCar"
SCREEN_PARTS: list[str] = ["slot/background", "Content"]
POPUP_PARTS: list[str] = SCREEN_PARTS + ["Popups"]

# Each screen with the parts that it can have, and the parts that its layer Content can have.
SCREENS: dict[str, tuple[list[str], list[str]]] = {
    PORTRAIT_SCREEN: (SCREEN_PARTS, ["Main", "ButtonBar"]),
    DEVICES_SCREEN: (POPUP_PARTS, ["Main", "ButtonBar"]),
    "screen/ConversationChats": (POPUP_PARTS, ["Main", "ButtonBar"]),
    "screen/ConversationMenu": (POPUP_PARTS, ["Main", "ButtonBar"]),
    LANDSCAPE_SCREEN: (SCREEN_PARTS, ["Main", "ButtonColumn"]),
    CAR_SCREEN: (SCREEN_PARTS, ["Main", "ButtonBar"]),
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
        Prop.FILL: "fill", Prop.STROKE: "glow", Prop.STROKE_WIDTH: "glowReach", Prop.RADIUS: "radius",
        Prop.WIDTH: "width", Prop.HEIGHT: "height", Prop.GAP: "gap", Prop.PAD_START: "paddingStart",
        Prop.PAD_TOP: "paddingTop", Prop.PAD_END: "paddingEnd", Prop.PAD_BOTTOM: "paddingBottom",
        Prop.AXIS: "axis", Prop.HUG_WIDTH: "hugWidth", Prop.MAX_WIDTH: "maxWidth", Prop.ICON_COLOR: "iconColor",
        Prop.OPACITY: "opacity",
    }
    return [Rule(token=f"{token}.{names[prop]}", address=address, prop=prop, use=f"the {prop.value} of {use}") for prop in props]


PADDING: list[Prop] = [Prop.PAD_START, Prop.PAD_TOP, Prop.PAD_END, Prop.PAD_BOTTOM]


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

    result.append(Rule(token="opacity.behindPopup", address=f"{PAGE_TOKENS} > opacity/behindPopup", prop=Prop.OPACITY,
                       use="the conversation and the command field behind an open popup"))
    result.append(Rule(token="size.dot", address=f"{PAGE_TOKENS} > size/dot", prop=Prop.WIDTH,
                       use="the side of a dot of a circle or of a glow"))
    result.append(Rule(token="size.popupMax.width", address=f"{PAGE_TOKENS} > size/popupMax", prop=Prop.WIDTH,
                       use="the largest width of the device lists and of the chats"))
    result.append(Rule(token="size.popupMax.height", address=f"{PAGE_TOKENS} > size/popupMax", prop=Prop.HEIGHT,
                       use="the largest height of the chats"))
    result.append(Rule(token="text.carEntry.size", address=f"{PAGE_TOKENS} > text/carEntry", prop=Prop.FONT_SIZE,
                       use="the text size of a reply on the screen of a car: each entry grows by the same factor"))
    result.append(Rule(token="text.carBubble.size", address=f"{PAGE_TOKENS} > text/carBubble", prop=Prop.FONT_SIZE,
                       use="the text size of the text of a bubble on the screen of a car"))
    result += _box(token="highlight", address=f"{PAGE_TOKENS} > highlight/peak", use="the peak of the highlight of the spoken words",
                   props=[Prop.FILL, Prop.STROKE, Prop.STROKE_WIDTH])

    white: str = variant(name="RoundButton", values={"circle": "white"})
    result += [
        Rule(token="roundButton.size", address=white, prop=Prop.WIDTH, use="the touch size of a button"),
        Rule(token="roundButton.circleSize", address=f"{white} > circle", prop=Prop.WIDTH, use="the circle of a button"),
        Rule(token="roundButton.core", address=f"{white} > circle", prop=Prop.CIRCLE_CORE, use="the opaque part of the circle of a button"),
        Rule(token="roundButton.iconSize", address=f"{white} > icon", prop=Prop.WIDTH, use="the icon of a button"),
        Rule(token="roundButton.iconColor", address=f"{white} > icon", prop=Prop.ICON_COLOR, use="the icon of a button"),
    ]
    for circle in CIRCLES:
        result.append(Rule(token=f"roundButton.{circle}.color", address=variant(name="RoundButton", values={"circle": circle}) + " > circle",
                           prop=Prop.CIRCLE_COLOR, use=f"the {circle} circle of a button"))

    popup: str = f"{PAGE_COMPONENTS} > Popup"
    result += _box(token="popup", address=popup, use="the popups Chats and Menu",
                   props=[Prop.FILL, Prop.STROKE, Prop.STROKE_WIDTH, Prop.RADIUS, Prop.WIDTH] + PADDING)

    panel: str = f"{PAGE_COMPONENTS} > DevicePanel"
    result += _box(token="devicePanel", address=panel, use="the device lists",
                   props=[Prop.FILL, Prop.STROKE, Prop.STROKE_WIDTH, Prop.RADIUS, Prop.GAP] + PADDING)
    result += _text(token="devicePanel.title", address=f"{panel} > title", use="the titles Input and Output")
    plain_item: str = variant(name="DeviceItem", values={"chosen": "false", "inUse": "false"})
    result += _box(token="deviceItem", address=plain_item, use="a device in a list",
                   props=[Prop.HEIGHT, Prop.RADIUS, Prop.PAD_START, Prop.PAD_END])
    result += _box(token="deviceItem", address=variant(name="DeviceItem", values={"chosen": "true", "inUse": "false"}),
                   use="the chosen device in a list", props=[Prop.STROKE, Prop.STROKE_WIDTH])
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
    actions: str = f"{PAGE_COMPONENTS} > EntryActions"
    result += _box(token="entryActions", address=actions, use="the icons Copy and Replay below an entry",
                   props=[Prop.AXIS, Prop.GAP, Prop.ICON_COLOR])
    result += [
        Rule(token="entryActions.buttonWidth", address=f"{actions} > copy", prop=Prop.WIDTH, use="the touch width of the icons Copy and Replay"),
        Rule(token="entryActions.buttonHeight", address=f"{actions} > copy", prop=Prop.HEIGHT, use="the touch height of the icons Copy and Replay"),
        Rule(token="entryActions.iconSize", address=f"{actions} > copy > glyph", prop=Prop.WIDTH, use="the size of the icons Copy and Replay"),
    ]

    field: str = variant(name="CommandField", values={"state": "text"})
    empty_field: str = variant(name="CommandField", values={"state": "empty"})
    result += _box(token="commandField", address=field, use="the command field with a text",
                   props=[Prop.FILL, Prop.STROKE, Prop.STROKE_WIDTH, Prop.RADIUS, Prop.HEIGHT] + PADDING)
    result.append(Rule(token="commandField.emptyFill", address=empty_field, prop=Prop.FILL, use="the fill of the command field without a text"))
    result += _text(token="commandField.placeholder", address=f"{empty_field} > placeholder", use="the hint of the command field")

    work: str = f"{PAGE_COMPONENTS} > WorkStatus"
    for line, line_address, line_use in (
        ("session", f"{PAGE_COMPONENTS} > StatusArea > connection", "the three lines above the conversation"),
        ("work", f"{work} > work", "the line with the work of the agent"),
        ("background", f"{work} > background", "the line with the background tasks"),
        ("error", f"{work} > error", "the line with an error"),
    ):
        result += _text(token=f"status.{line}", address=line_address, use=line_use)
        result.append(Rule(token=f"status.{line}.lineHeight", address=line_address, prop=Prop.LINE_HEIGHT, use=f"the line height of {line_use}"))
    result += _box(token="status.work", address=work, use="the lines below the entries", props=PADDING)

    result += _box(token="closeBar", address=f"{PAGE_COMPONENTS} > CloseBar", use="the bar with the button Close", props=[Prop.FILL] + PADDING)

    for tone in TONES:
        background: str = variant(name="Background", values={"tone": tone})
        result.append(Rule(token=f"background.tone.{tone}.fill", address=background, prop=Prop.FILL,
                           use=f"the background colour of the state tone {tone}", required=True))
        result.append(Rule(token=f"background.tone.{tone}.circle", address=f"{background} > circle", prop=Prop.FILL,
                           use=f"the animated circle of the state tone {tone}", required=True))
    flames: str = f"{PAGE_COMPONENTS} > Flames"
    for part in FLAME_COLORS:
        result.append(Rule(token=f"background.flame.{part}", address=f"{flames} > flame/{part}", prop=Prop.FILL,
                           use=f"the {part} colour of a flame", required=True))
    result.append(Rule(token="background.flame.baseline", address=f"{flames} > flame/baseline", prop=Prop.Y_FRACTION,
                       use="the line on which the flames stand"))

    for name, screen in (("portrait", PORTRAIT_SCREEN), ("landscape", LANDSCAPE_SCREEN), ("car", CAR_SCREEN)):
        content: str = f"{PAGE_SCREENS} > {screen} > Content"
        result += _box(token=f"screen.{name}", address=content, use=f"the view Conversation in {screen}", props=[Prop.GAP] + PADDING)
        result.append(Rule(token=f"screen.{name}.mainGap", address=f"{content} > Main", prop=Prop.GAP,
                           use=f"the gap between the status, the conversation and the command field in {screen}"))
    bar: str = f"{PAGE_SCREENS} > {PORTRAIT_SCREEN} > Content > Main > CommandBar"
    result.append(Rule(token="screen.portrait.commandBarGap", address=bar, prop=Prop.GAP, use="the gap between the command field and the button Send"))
    result.append(Rule(token="screen.portrait.sendSize", address=f"{bar} > Send", prop=Prop.WIDTH, use="the touch size of the button Send"))
    result.append(Rule(token="screen.car.buttonGap", address=f"{PAGE_SCREENS} > {CAR_SCREEN} > Content > ButtonBar", prop=Prop.GAP,
                       use="the gap between the buttons on the screen of a car"))
    result.append(Rule(token="screen.car.height", address=f"{PAGE_SCREENS} > {CAR_SCREEN}", prop=Prop.HEIGHT,
                       use="the height of the view on each car screen: the content grows with the screen", required=True))
    result += _box(token="screen.popups", address=f"{PAGE_SCREENS} > {DEVICES_SCREEN} > Popups",
                   use="the place of the popups and the gap between the device lists", props=[Prop.GAP] + PADDING)
    return result
