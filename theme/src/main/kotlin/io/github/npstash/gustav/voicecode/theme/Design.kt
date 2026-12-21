package io.github.npstash.gustav.voicecode.theme

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The direction in which an auto layout of the design puts its parts. */
enum class Axis { Row, Column }

/** The fill, the outline and the corners of a part. */
data class BoxLook(val fill: Color, val stroke: Color, val strokeWidth: Dp, val radius: Dp)

/** The colours of a part in one state: its fill, its outline, and its text and icon. */
data class StateColors(val fill: Color, val stroke: Color, val content: Color)

private fun text(size: Float, weight: Int, color: Long, italic: Boolean = false, lineHeight: Float? = null): TextStyle =
    TextStyle(
        fontSize = size.sp,
        fontWeight = FontWeight(weight = weight),
        color = Color(color),
        fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
        lineHeight = lineHeight?.sp ?: TextStyle.Default.lineHeight,
    )

private fun padding(start: Float, top: Float, end: Float, bottom: Float): PaddingValues =
    PaddingValues(start = start.dp, top = top.dp, end = end.dp, bottom = bottom.dp)

/** The kinds of the buttons of the view Conversation. */
enum class ControlKind { Connection, Mic, Voice }

/** The states of a button of the view Conversation. Only the connection has the state Connecting. */
enum class ControlState { Active, Inactive, Connecting }

/** The design of the parts of the view Conversation, from the Figma file of the app. */
object Design {
    object Screen {
        val padding: PaddingValues = padding(
            start = Tokens.screenConversationPaddingStart,
            top = Tokens.screenConversationPaddingTop,
            end = Tokens.screenConversationPaddingEnd,
            bottom = Tokens.screenConversationPaddingBottom,
        )
        val gap: Dp = Tokens.screenConversationGap.dp
        val buttonRowGap: Dp = Tokens.screenConversationButtonRowGap.dp
        val deviceRowGap: Dp = Tokens.screenConversationDeviceRowGap.dp
        val commandBarGap: Dp = Tokens.screenConversationCommandBarGap.dp

        /** The distances of the animated background from the left, top and right edges of the screen and from the bar of the views. */
        val background: PaddingValues = padding(
            start = Tokens.screenConversationBackgroundStart,
            top = Tokens.screenConversationBackgroundTop,
            end = Tokens.screenConversationBackgroundEnd,
            bottom = Tokens.screenConversationBackgroundBottom,
        )
    }

    object Status {
        val agent: TextStyle = text(Tokens.statusAgentSize, Tokens.statusAgentWeight, Tokens.statusAgentColor, Tokens.statusAgentItalic, Tokens.statusAgentLineHeight)
        val action: TextStyle = text(Tokens.statusActionSize, Tokens.statusActionWeight, Tokens.statusActionColor, Tokens.statusActionItalic, Tokens.statusActionLineHeight)
        val error: TextStyle = text(Tokens.statusErrorSize, Tokens.statusErrorWeight, Tokens.statusErrorColor, Tokens.statusErrorItalic, Tokens.statusErrorLineHeight)

        /** The height of one line of the status area: the largest line height of its lines. */
        val lineHeight: Float = maxOf(Tokens.statusAgentLineHeight, Tokens.statusActionLineHeight, Tokens.statusErrorLineHeight)
    }

    object ControlButton {
        val height: Dp = Tokens.controlButtonHeight.dp
        val radius: Dp = Tokens.controlButtonRadius.dp
        val strokeWidth: Dp = Tokens.controlButtonStrokeWidth.dp
        val gap: Dp = Tokens.controlButtonGap.dp
        val padding: PaddingValues = padding(start = Tokens.controlButtonPaddingStart, top = 0f, end = Tokens.controlButtonPaddingEnd, bottom = 0f)
        val iconSize: Dp = Tokens.controlButtonIconSize.dp
        val label: TextStyle = TextStyle(fontSize = Tokens.controlButtonLabelSize.sp, fontWeight = FontWeight(weight = Tokens.controlButtonLabelWeight))

        fun colors(kind: ControlKind, state: ControlState): StateColors = when (kind) {
            ControlKind.Connection -> when (state) {
                ControlState.Active -> StateColors(
                    fill = Color(Tokens.controlButtonConnectionActiveFill),
                    stroke = Color(Tokens.controlButtonConnectionActiveStroke),
                    content = Color(Tokens.controlButtonConnectionActiveContent),
                )
                ControlState.Inactive -> StateColors(
                    fill = Color(Tokens.controlButtonConnectionInactiveFill),
                    stroke = Color(Tokens.controlButtonConnectionInactiveStroke),
                    content = Color(Tokens.controlButtonConnectionInactiveContent),
                )
                ControlState.Connecting -> StateColors(
                    fill = Color(Tokens.controlButtonConnectionConnectingFill),
                    stroke = Color(Tokens.controlButtonConnectionConnectingStroke),
                    content = Color(Tokens.controlButtonConnectionConnectingContent),
                )
            }
            ControlKind.Mic -> if (state == ControlState.Active) {
                StateColors(
                    fill = Color(Tokens.controlButtonMicActiveFill),
                    stroke = Color(Tokens.controlButtonMicActiveStroke),
                    content = Color(Tokens.controlButtonMicActiveContent),
                )
            } else {
                StateColors(
                    fill = Color(Tokens.controlButtonMicInactiveFill),
                    stroke = Color(Tokens.controlButtonMicInactiveStroke),
                    content = Color(Tokens.controlButtonMicInactiveContent),
                )
            }
            ControlKind.Voice -> if (state == ControlState.Active) {
                StateColors(
                    fill = Color(Tokens.controlButtonVoiceActiveFill),
                    stroke = Color(Tokens.controlButtonVoiceActiveStroke),
                    content = Color(Tokens.controlButtonVoiceActiveContent),
                )
            } else {
                StateColors(
                    fill = Color(Tokens.controlButtonVoiceInactiveFill),
                    stroke = Color(Tokens.controlButtonVoiceInactiveStroke),
                    content = Color(Tokens.controlButtonVoiceInactiveContent),
                )
            }
        }
    }

    object DevicePanel {
        val look: BoxLook = BoxLook(
            fill = Color(Tokens.devicePanelFill),
            stroke = Color(Tokens.devicePanelStroke),
            strokeWidth = Tokens.devicePanelStrokeWidth.dp,
            radius = Tokens.devicePanelRadius.dp,
        )
        val gap: Dp = Tokens.devicePanelGap.dp
        val padding: PaddingValues = padding(
            start = Tokens.devicePanelPaddingStart,
            top = Tokens.devicePanelPaddingTop,
            end = Tokens.devicePanelPaddingEnd,
            bottom = Tokens.devicePanelPaddingBottom,
        )
        val title: TextStyle = text(Tokens.devicePanelTitleSize, Tokens.devicePanelTitleWeight, Tokens.devicePanelTitleColor)
    }

    /** The look of a device in a list: the fill shows the choice of the user, the name shows the device in use. */
    data class DeviceLook(val fill: Color, val label: TextStyle)

    object DeviceItem {
        val height: Dp = Tokens.deviceItemHeight.dp
        val radius: Dp = Tokens.deviceItemRadius.dp
        val padding: PaddingValues = padding(start = Tokens.deviceItemPaddingStart, top = 0f, end = Tokens.deviceItemPaddingEnd, bottom = 0f)
        val note: TextStyle = text(Tokens.deviceItemNoteSize, Tokens.deviceItemNoteWeight, Tokens.deviceItemNoteColor)

        fun look(chosen: Boolean, inUse: Boolean): DeviceLook {
            val fill: Long
            val color: Long
            val weight: Int
            when {
                chosen && inUse -> {
                    fill = Tokens.deviceItemChosenInUseFill
                    color = Tokens.deviceItemChosenInUseLabelColor
                    weight = Tokens.deviceItemChosenInUseLabelWeight
                }
                chosen -> {
                    fill = Tokens.deviceItemChosenFill
                    color = Tokens.deviceItemChosenLabelColor
                    weight = Tokens.deviceItemChosenLabelWeight
                }
                inUse -> {
                    fill = Tokens.deviceItemOtherInUseFill
                    color = Tokens.deviceItemOtherInUseLabelColor
                    weight = Tokens.deviceItemOtherInUseLabelWeight
                }
                else -> {
                    fill = Tokens.deviceItemOtherFill
                    color = Tokens.deviceItemOtherLabelColor
                    weight = Tokens.deviceItemOtherLabelWeight
                }
            }
            return DeviceLook(fill = Color(fill), label = text(size = Tokens.deviceItemLabelSize, weight = weight, color = color))
        }
    }

    object ConversationPanel {
        val look: BoxLook = BoxLook(
            fill = Color(Tokens.conversationPanelFill),
            stroke = Color(Tokens.conversationPanelStroke),
            strokeWidth = Tokens.conversationPanelStrokeWidth.dp,
            radius = Tokens.conversationPanelRadius.dp,
        )
        val gap: Dp = Tokens.conversationPanelGap.dp
        val padding: PaddingValues = padding(
            start = Tokens.conversationPanelPaddingStart,
            top = Tokens.conversationPanelPaddingTop,
            end = Tokens.conversationPanelPaddingEnd,
            bottom = Tokens.conversationPanelPaddingBottom,
        )
    }

    /** The kinds of the entries of the conversation. */
    enum class BubbleKind { Spoken, Typed, Reply, Notice }

    /** The look of an entry. `hugWidth`: the entry is as wide as its text, up to `maxWidth`; else it fills the row. */
    data class BubbleLook(
        val fill: Color,
        val radius: Dp,
        val padding: PaddingValues,
        val hugWidth: Boolean,
        val maxWidth: Dp,
        val header: TextStyle,
        val text: TextStyle,
    )

    object Bubble {
        val spoken: BubbleLook = BubbleLook(
            fill = Color(Tokens.bubbleSpokenFill),
            radius = Tokens.bubbleSpokenRadius.dp,
            padding = padding(Tokens.bubbleSpokenPaddingStart, Tokens.bubbleSpokenPaddingTop, Tokens.bubbleSpokenPaddingEnd, Tokens.bubbleSpokenPaddingBottom),
            hugWidth = Tokens.bubbleSpokenHugWidth,
            maxWidth = Tokens.bubbleSpokenMaxWidth.dp,
            header = text(Tokens.bubbleSpokenHeaderSize, Tokens.bubbleSpokenHeaderWeight, Tokens.bubbleSpokenHeaderColor),
            text = text(Tokens.bubbleSpokenTextSize, Tokens.bubbleSpokenTextWeight, Tokens.bubbleSpokenTextColor),
        )
        val typed: BubbleLook = BubbleLook(
            fill = Color(Tokens.bubbleTypedFill),
            radius = Tokens.bubbleTypedRadius.dp,
            padding = padding(Tokens.bubbleTypedPaddingStart, Tokens.bubbleTypedPaddingTop, Tokens.bubbleTypedPaddingEnd, Tokens.bubbleTypedPaddingBottom),
            hugWidth = Tokens.bubbleTypedHugWidth,
            maxWidth = Tokens.bubbleTypedMaxWidth.dp,
            header = text(Tokens.bubbleTypedHeaderSize, Tokens.bubbleTypedHeaderWeight, Tokens.bubbleTypedHeaderColor),
            text = text(Tokens.bubbleTypedTextSize, Tokens.bubbleTypedTextWeight, Tokens.bubbleTypedTextColor),
        )
        val reply: BubbleLook = BubbleLook(
            fill = Color(Tokens.bubbleReplyFill),
            radius = Tokens.bubbleReplyRadius.dp,
            padding = padding(Tokens.bubbleReplyPaddingStart, Tokens.bubbleReplyPaddingTop, Tokens.bubbleReplyPaddingEnd, Tokens.bubbleReplyPaddingBottom),
            hugWidth = Tokens.bubbleReplyHugWidth,
            maxWidth = Tokens.bubbleReplyMaxWidth.dp,
            header = text(Tokens.bubbleReplyHeaderSize, Tokens.bubbleReplyHeaderWeight, Tokens.bubbleReplyHeaderColor),
            text = text(Tokens.bubbleReplyTextSize, Tokens.bubbleReplyTextWeight, Tokens.bubbleReplyTextColor),
        )
        val notice: BubbleLook = BubbleLook(
            fill = Color(Tokens.bubbleNoticeFill),
            radius = Tokens.bubbleNoticeRadius.dp,
            padding = padding(Tokens.bubbleNoticePaddingStart, Tokens.bubbleNoticePaddingTop, Tokens.bubbleNoticePaddingEnd, Tokens.bubbleNoticePaddingBottom),
            hugWidth = Tokens.bubbleNoticeHugWidth,
            maxWidth = Tokens.bubbleNoticeMaxWidth.dp,
            header = text(Tokens.bubbleNoticeHeaderSize, Tokens.bubbleNoticeHeaderWeight, Tokens.bubbleNoticeHeaderColor),
            text = text(Tokens.bubbleNoticeTextSize, Tokens.bubbleNoticeTextWeight, Tokens.bubbleNoticeTextColor),
        )

        fun look(kind: BubbleKind): BubbleLook = when (kind) {
            BubbleKind.Spoken -> spoken
            BubbleKind.Typed -> typed
            BubbleKind.Reply -> reply
            BubbleKind.Notice -> notice
        }

        /** The icons Copy and Replay of an entry: their direction, the gap, the colour, the touch size and the icon size. */
        val actionsAxis: Axis = Tokens.bubbleActionsAxis
        val actionsGap: Dp = Tokens.bubbleActionsGap.dp
        val actionsColor: Color = Color(Tokens.bubbleActionsIconColor)
        val actionSize: Dp = Tokens.bubbleActionsButtonSize.dp
        val actionIconSize: Dp = Tokens.bubbleActionsIconSize.dp
    }

    object CommandField {
        val look: BoxLook = BoxLook(
            fill = Color(Tokens.commandFieldFill),
            stroke = Color(Tokens.commandFieldStroke),
            strokeWidth = Tokens.commandFieldStrokeWidth.dp,
            radius = Tokens.commandFieldRadius.dp,
        )
        val height: Dp = Tokens.commandFieldHeight.dp
        val padding: PaddingValues = padding(
            start = Tokens.commandFieldPaddingStart,
            top = Tokens.commandFieldPaddingTop,
            end = Tokens.commandFieldPaddingEnd,
            bottom = Tokens.commandFieldPaddingBottom,
        )
        val placeholder: TextStyle = text(Tokens.commandFieldPlaceholderSize, Tokens.commandFieldPlaceholderWeight, Tokens.commandFieldPlaceholderColor)
    }

    object SendButton {
        val size: Dp = Tokens.sendButtonWidth.dp
        val iconSize: Dp = Tokens.sendButtonIconSize.dp
        val enabledFill: Color = Color(Tokens.sendButtonEnabledFill)
        val enabledIcon: Color = Color(Tokens.sendButtonEnabledIconColor)
        val disabledFill: Color = Color(Tokens.sendButtonDisabledFill)
        val disabledIcon: Color = Color(Tokens.sendButtonDisabledIconColor)
    }

    /** The look of a view in the bar of the views: the mark behind the icon, the icon and the label. */
    data class NavLook(val indicator: Color, val icon: Color, val label: TextStyle)

    object NavBar {
        val fill: Color = Color(Tokens.navBarFill)
        val selected: NavLook = NavLook(
            indicator = Color(Tokens.navItemSelectedIndicatorFill),
            icon = Color(Tokens.navItemSelectedIconColor),
            label = text(Tokens.navItemSelectedLabelSize, Tokens.navItemSelectedLabelWeight, Tokens.navItemSelectedLabelColor),
        )
        val unselected: NavLook = NavLook(
            indicator = Color(Tokens.navItemUnselectedIndicatorFill),
            icon = Color(Tokens.navItemUnselectedIconColor),
            label = text(Tokens.navItemUnselectedLabelSize, Tokens.navItemUnselectedLabelWeight, Tokens.navItemUnselectedLabelColor),
        )
    }

    /** The bar of the views at the left side in landscape. Its items have the look of the items of NavBar. */
    object NavRail {
        val fill: Color = Color(Tokens.navRailFill)
        val width: Dp = Tokens.navRailWidth.dp
    }

    /** The view Conversation in landscape: from left to right the status and the conversation, the device lists and the buttons. */
    object Landscape {
        val padding: PaddingValues = padding(
            start = Tokens.screenLandscapePaddingStart,
            top = Tokens.screenLandscapePaddingTop,
            end = Tokens.screenLandscapePaddingEnd,
            bottom = Tokens.screenLandscapePaddingBottom,
        )
        val gap: Dp = Tokens.screenLandscapeGap.dp
        val mainColumnGap: Dp = Tokens.screenLandscapeMainColumnGap.dp
        val deviceColumnGap: Dp = Tokens.screenLandscapeDeviceColumnGap.dp
        val deviceColumnWidth: Dp = Tokens.screenLandscapeDeviceColumnWidth.dp
        val buttonColumnGap: Dp = Tokens.screenLandscapeButtonColumnGap.dp
        val buttonColumnWidth: Dp = Tokens.screenLandscapeButtonColumnWidth.dp

        /** The distances of the animated background from the four edges of the screen. */
        val background: PaddingValues = padding(
            start = Tokens.screenLandscapeBackgroundStart,
            top = Tokens.screenLandscapeBackgroundTop,
            end = Tokens.screenLandscapeBackgroundEnd,
            bottom = Tokens.screenLandscapeBackgroundBottom,
        )
    }

    /** The flames of the background: the colours as red, green and blue from 0 to 1, and the line as a part of the height. */
    object Flames {
        val edge: Color = Color(Tokens.backgroundFlameEdge)
        val middle: Color = Color(Tokens.backgroundFlameMiddle)
        val core: Color = Color(Tokens.backgroundFlameCore)
        const val BASELINE: Float = Tokens.backgroundFlameBaseline
    }

    /** The opacity of a part that the user cannot use now. */
    const val DISABLED_OPACITY: Float = Tokens.opacityDisabled
}
