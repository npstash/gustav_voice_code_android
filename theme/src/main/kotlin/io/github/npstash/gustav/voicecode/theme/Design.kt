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

/** The fill, the glow outside of the contour with its reach, and the corners of a part. */
data class BoxLook(val fill: Color, val glow: Color, val glowReach: Dp, val radius: Dp)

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

/** The design of the parts of the view Conversation, from the Figma file of the app. */
object Design {
    /** The view Conversation in a window that is higher than wide. */
    object Portrait {
        val padding: PaddingValues = padding(
            start = Tokens.screenPortraitPaddingStart,
            top = Tokens.screenPortraitPaddingTop,
            end = Tokens.screenPortraitPaddingEnd,
            bottom = Tokens.screenPortraitPaddingBottom,
        )

        /** The gap between the main part and the bar of the buttons. */
        val gap: Dp = Tokens.screenPortraitGap.dp

        /** The gap between the status, the conversation and the command field. */
        val mainGap: Dp = Tokens.screenPortraitMainGap.dp
        val commandBarGap: Dp = Tokens.screenPortraitCommandBarGap.dp

        /** The touch size of the button Send. */
        val sendSize: Dp = Tokens.screenPortraitSendSize.dp
    }

    /** The view Conversation in a window that is wider than high, with the bar of the buttons at the right side. */
    object Landscape {
        val padding: PaddingValues = padding(
            start = Tokens.screenLandscapePaddingStart,
            top = Tokens.screenLandscapePaddingTop,
            end = Tokens.screenLandscapePaddingEnd,
            bottom = Tokens.screenLandscapePaddingBottom,
        )
        val gap: Dp = Tokens.screenLandscapeGap.dp
        val mainGap: Dp = Tokens.screenLandscapeMainGap.dp
    }

    /** The view Conversation on the screen of a car. */
    object Car {
        val padding: PaddingValues = padding(
            start = Tokens.screenCarPaddingStart,
            top = Tokens.screenCarPaddingTop,
            end = Tokens.screenCarPaddingEnd,
            bottom = Tokens.screenCarPaddingBottom,
        )
        val gap: Dp = Tokens.screenCarGap.dp
        val mainGap: Dp = Tokens.screenCarMainGap.dp
        val buttonGap: Dp = Tokens.screenCarButtonGap.dp

        /** The height that the view has on each car screen: the content grows with the area. */
        val height: Dp = Tokens.screenCarHeight.dp

        /** The width that a row of this number of buttons needs. */
        fun widthOf(buttons: Int): Dp =
            (Tokens.screenCarPaddingStart + Tokens.screenCarPaddingEnd).dp + RoundButton.size * buttons + buttonGap * (buttons - 1)

        /** The size of the entries as a multiple of their size on the phone. */
        val entryScale: Float = Tokens.textCarEntrySize / Tokens.bubbleReplyTextSize

        /** The size of the text of a bubble as a multiple of its size in an entry of the car. */
        val bubbleTextScale: Float = Tokens.textCarBubbleSize / Tokens.textCarEntrySize
    }

    object Status {
        val session: TextStyle = text(Tokens.statusSessionSize, Tokens.statusSessionWeight, Tokens.statusSessionColor, lineHeight = Tokens.statusSessionLineHeight)
        val work: TextStyle = text(Tokens.statusWorkSize, Tokens.statusWorkWeight, Tokens.statusWorkColor, lineHeight = Tokens.statusWorkLineHeight)

        /** The line about the background tasks. */
        val background: TextStyle = text(Tokens.statusBackgroundSize, Tokens.statusBackgroundWeight, Tokens.statusBackgroundColor, lineHeight = Tokens.statusBackgroundLineHeight)
        val error: TextStyle = text(Tokens.statusErrorSize, Tokens.statusErrorWeight, Tokens.statusErrorColor, lineHeight = Tokens.statusErrorLineHeight)
        val workPadding: PaddingValues = padding(
            start = Tokens.statusWorkPaddingStart,
            top = Tokens.statusWorkPaddingTop,
            end = Tokens.statusWorkPaddingEnd,
            bottom = Tokens.statusWorkPaddingBottom,
        )
    }

    /** A button: an icon on a circle of dots. The dots fade from the end of the opaque core to the edge of the circle. */
    object RoundButton {
        val size: Dp = Tokens.roundButtonSize.dp
        val circleSize: Dp = Tokens.roundButtonCircleSize.dp

        /** The part of the radius in which the circle stays opaque. */
        const val CORE: Float = Tokens.roundButtonCore
        val iconSize: Dp = Tokens.roundButtonIconSize.dp
        val icon: Color = Color(Tokens.roundButtonIconColor)
        val white: Color = Color(Tokens.roundButtonWhiteColor)
        val blue: Color = Color(Tokens.roundButtonBlueColor)
        val red: Color = Color(Tokens.roundButtonRedColor)
        val green: Color = Color(Tokens.roundButtonGreenColor)
    }

    /** The side of a dot of a circle or of a glow, and of each empty place around it. */
    val dotSize: Dp = Tokens.sizeDot.dp

    /** The peak of the highlight of the spoken words: the colour of the text, and the colour and the reach of its glow. */
    object Highlight {
        val color: Color = Color(Tokens.highlightFill)
        val glow: Color = Color(Tokens.highlightGlow)
        val glowReach: Dp = Tokens.highlightGlowReach.dp
    }

    /** The popups over the view Conversation. */
    object Popup {
        val look: BoxLook = BoxLook(
            fill = Color(Tokens.popupFill),
            glow = Color(Tokens.popupGlow),
            glowReach = Tokens.popupGlowReach.dp,
            radius = Tokens.popupRadius.dp,
        )
        val padding: PaddingValues = padding(
            start = Tokens.popupPaddingStart,
            top = Tokens.popupPaddingTop,
            end = Tokens.popupPaddingEnd,
            bottom = Tokens.popupPaddingBottom,
        )
        val menuWidth: Dp = Tokens.popupWidth.dp
        val maxWidth: Dp = Tokens.sizePopupMaxWidth.dp
        val maxHeight: Dp = Tokens.sizePopupMaxHeight.dp

        /** The distances of a popup from the edges of its area, and the gap between the two device lists. */
        val margin: PaddingValues = padding(
            start = Tokens.screenPopupsPaddingStart,
            top = Tokens.screenPopupsPaddingTop,
            end = Tokens.screenPopupsPaddingEnd,
            bottom = Tokens.screenPopupsPaddingBottom,
        )
        val gap: Dp = Tokens.screenPopupsGap.dp

        /** The opacity of the conversation and of the command field behind an open popup. */
        const val BEHIND_OPACITY: Float = Tokens.opacityBehindPopup
    }

    /** The bar of a view that has only the button Close. */
    object CloseBar {
        val fill: Color = Color(Tokens.closeBarFill)
        val padding: PaddingValues = padding(
            start = Tokens.closeBarPaddingStart,
            top = Tokens.closeBarPaddingTop,
            end = Tokens.closeBarPaddingEnd,
            bottom = Tokens.closeBarPaddingBottom,
        )
    }

    object DevicePanel {
        val look: BoxLook = BoxLook(
            fill = Color(Tokens.devicePanelFill),
            glow = Color(Tokens.devicePanelGlow),
            glowReach = Tokens.devicePanelGlowReach.dp,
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

    /** The look of a device in a list: the glow shows the choice of the user, the colour of the name shows the device in use. */
    data class DeviceLook(val box: BoxLook, val label: TextStyle)

    object DeviceItem {
        val height: Dp = Tokens.deviceItemHeight.dp

        /** The space around an entry for the glow of a chosen entry. */
        val glowReach: Dp = Tokens.deviceItemGlowReach.dp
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
            val box = BoxLook(
                fill = Color(fill),
                glow = if (chosen) Color(Tokens.deviceItemGlow) else Color.Transparent,
                glowReach = glowReach,
                radius = radius,
            )
            return DeviceLook(box = box, label = text(size = Tokens.deviceItemLabelSize, weight = weight, color = color))
        }
    }

    object ConversationPanel {
        val look: BoxLook = BoxLook(
            fill = Color(Tokens.conversationPanelFill),
            glow = Color(Tokens.conversationPanelGlow),
            glowReach = Tokens.conversationPanelGlowReach.dp,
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

        /** The icons Copy and Replay below an entry: their direction, the gap, the colour, the touch size and the icon size. */
        val actionsAxis: Axis = Tokens.entryActionsAxis
        val actionsGap: Dp = Tokens.entryActionsGap.dp
        val actionsColor: Color = Color(Tokens.entryActionsIconColor)
        val actionWidth: Dp = Tokens.entryActionsButtonWidth.dp
        val actionHeight: Dp = Tokens.entryActionsButtonHeight.dp
        val actionIconSize: Dp = Tokens.entryActionsIconSize.dp
    }

    object CommandField {
        val look: BoxLook = BoxLook(
            fill = Color(Tokens.commandFieldFill),
            glow = Color(Tokens.commandFieldGlow),
            glowReach = Tokens.commandFieldGlowReach.dp,
            radius = Tokens.commandFieldRadius.dp,
        )

        /** The fill of the field without a text. */
        val emptyFill: Color = Color(Tokens.commandFieldEmptyFill)
        val height: Dp = Tokens.commandFieldHeight.dp
        val padding: PaddingValues = padding(
            start = Tokens.commandFieldPaddingStart,
            top = Tokens.commandFieldPaddingTop,
            end = Tokens.commandFieldPaddingEnd,
            bottom = Tokens.commandFieldPaddingBottom,
        )
        val placeholder: TextStyle = text(Tokens.commandFieldPlaceholderSize, Tokens.commandFieldPlaceholderWeight, Tokens.commandFieldPlaceholderColor)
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
