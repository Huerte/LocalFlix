package com.sarge.localflix.desktop.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState

/** The small set of controls every screen is built from. Add a new control here, not inside a screen. */

enum class LfButtonStyle { Primary, Secondary, Quiet, Danger }

private val Corner = RoundedCornerShape(6.dp)

/** A button. Primary is red: use it once per screen, for the main action. */
@Composable
fun LfButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: LfButtonStyle = LfButtonStyle.Secondary,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val bg by animateColorAsState(
        when (style) {
            LfButtonStyle.Primary -> if (hovered && enabled) LfColors.RedHover else LfColors.Red
            LfButtonStyle.Quiet -> if (hovered && enabled) LfColors.Hover else Color.Transparent
            else -> if (hovered && enabled) LfColors.Hover else LfColors.Raised
        },
        tween(120),
    )
    val fg = when {
        !enabled -> LfColors.Faint
        style == LfButtonStyle.Primary -> Color.White
        style == LfButtonStyle.Danger -> Color(0xFFFF6B72)
        style == LfButtonStyle.Quiet && !hovered -> LfColors.Dim
        else -> LfColors.Text
    }
    Row(
        modifier = modifier
            .height(34.dp)
            .focusRing(focused)
            .clip(Corner)
            .background(if (enabled) bg else LfColors.Raised.copy(alpha = 0.5f))
            .then(if (style == LfButtonStyle.Secondary || style == LfButtonStyle.Danger) Modifier.border(1.dp, LfColors.Line, Corner) else Modifier)
            .hoverable(interaction, enabled)
            .focusable(enabled, interaction)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (style == LfButtonStyle.Quiet) 10.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(text, color = fg, fontSize = 13.5.sp, fontWeight = if (style == LfButtonStyle.Primary) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
    }
}

/** A square icon-only button (close, previous, next). [label] is read by screen readers and shown nowhere else. */
@Composable
fun LfIconButton(icon: ImageVector, label: String, onClick: () -> Unit, tint: Color = LfColors.Dim, enabled: Boolean = true) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = Modifier
            .size(30.dp)
            .focusRing(focused)
            .clip(Corner)
            .background(if (hovered && enabled) LfColors.Hover else Color.Transparent)
            .hoverable(interaction, enabled)
            .focusable(enabled, interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = if (!enabled) LfColors.Faint else if (hovered) LfColors.Text else tint, modifier = Modifier.size(16.dp))
    }
}

/** An on/off switch in the Windows style: outlined when off, red when on. */
@Composable
fun LfToggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit, label: String) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val knob by animateDpAsState(if (checked) 20.dp else 4.dp, tween(140))
    val track by animateColorAsState(if (checked) (if (hovered) LfColors.RedHover else LfColors.Red) else Color.Transparent, tween(140))
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .width(40.dp)
            .height(20.dp)
            .focusRing(focused, 10.dp)
            .clip(shape)
            .background(track)
            .then(if (checked) Modifier else Modifier.border(1.dp, if (hovered) LfColors.Text else LfColors.Dim, shape))
            .hoverable(interaction)
            .focusable(interactionSource = interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interaction, indication = null, role = Role.Switch, onClickLabel = label) { onCheckedChange(!checked) },
    ) {
        Box(
            Modifier
                .offset(x = knob, y = 4.dp)
                .size(12.dp)
                .clip(CircleShape)
                .background(if (checked) Color.White else LfColors.Dim),
        )
    }
}

/** A one-line text field. The bottom edge turns red while you type in it, like Windows fields. */
@Composable
fun LfTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    leading: ImageVector? = null,
    onSubmit: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        interactionSource = interaction,
        cursorBrush = SolidColor(LfColors.Text),
        textStyle = TextStyle(color = LfColors.Text, fontSize = 13.5.sp, fontFamily = if (mono) LfType.mono else LfType.family),
        keyboardOptions = KeyboardOptions(imeAction = if (onSubmit != null) ImeAction.Search else ImeAction.Default),
        keyboardActions = KeyboardActions(onAny = { onSubmit?.invoke() }),
        modifier = modifier
            .height(34.dp)
            .clip(Corner)
            .background(if (focused) LfColors.Panel else if (hovered) LfColors.Hover else LfColors.Raised)
            .border(1.dp, LfColors.Line, Corner)
            .hoverable(interaction)
            .drawBehind {
                val w = if (focused) 2.dp.toPx() else 1.dp.toPx()
                drawLine(if (focused) LfColors.Red else LfColors.Faint, Offset(0f, size.height - w / 2), Offset(size.width, size.height - w / 2), w)
            },
        decorationBox = { inner ->
            Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (leading != null) {
                    Icon(leading, contentDescription = null, tint = LfColors.Faint, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(placeholder, color = LfColors.Faint, fontSize = 13.5.sp, maxLines = 1)
                    inner()
                }
            }
        },
    )
}

/** A thin dividing line. */
@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(LfColors.Line))
}

/** Small capital letters above a group: LIBRARY, POSTERS, THIS PC. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), modifier = modifier, color = LfColors.Faint, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
}

/** A white outline drawn just outside the control while you move through the app with the keyboard (Tab). Never after a mouse click. */
fun Modifier.focusRing(focused: Boolean, radius: Dp = 6.dp): Modifier =
    if (!(focused && LfInput.keyboard)) this else this.drawBehind {
        val out = 3.dp.toPx()
        drawRoundRect(
            color = LfColors.Focus,
            topLeft = Offset(-out, -out),
            size = Size(size.width + 2 * out, size.height + 2 * out),
            cornerRadius = CornerRadius(radius.toPx() + out),
            style = Stroke(2.dp.toPx()),
        )
    }

/** A small modal window with the app's look. Put the buttons last, in a [LfDialogButtons] row. */
@Composable
fun LfDialog(
    title: String,
    width: Dp = 460.dp,
    height: Dp = 300.dp,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    DialogWindow(onCloseRequest = onDismiss, title = title, resizable = false, state = rememberDialogState(width = width, height = height)) {
        LocalFlixTheme {
            Column(Modifier.fillMaxWidth().padding(LfSpace.xl), verticalArrangement = Arrangement.spacedBy(LfSpace.md)) {
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                content()
            }
        }
    }
}

@Composable
fun LfDialogButtons(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LfSpace.sm, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
        content()
    }
}
