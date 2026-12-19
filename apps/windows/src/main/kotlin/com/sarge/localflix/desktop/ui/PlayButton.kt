package com.sarge.localflix.desktop.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import kotlin.math.PI
import kotlin.math.sin

/**
 * The round red Play button that starts sharing, with a glow that beats like a heart:
 * two quick pulses, then a rest, every 1.4 seconds. Same rhythm as the phone app (MainActivity.startButton).
 * The button fills 75% of [size]; the glow grows into the rest.
 */
@Composable
fun BeatingPlayButton(size: Dp, onClick: () -> Unit, label: String = "Start sharing") {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val press by animateFloatAsState(if (pressed) 0.94f else 1f, tween(110))
    val t by rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing)))

    Canvas(
        modifier = Modifier
            .size(size)
            .scale(press)
            .hoverable(interaction)
            .focusable(interactionSource = interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .semantics { contentDescription = label }
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick),
    ) {
        val half = this.size.minDimension / 2
        pulse(t, start = 0f, strength = 0.6f, half = half)
        pulse(t, start = 0.2f, strength = 0.4f, half = half)

        val beat = 1f + 0.04f * bump(t, 0f) + 0.025f * bump(t, 0.2f)
        val r = half * 0.75f * beat
        drawCircle(if (hovered) LfColors.RedHover else LfColors.Red, radius = r)
        if (focused && LfInput.keyboard) drawCircle(LfColors.Focus, radius = r + 4f, style = Stroke(3f))

        // The play triangle from the phone app's ic_start (viewport 96: 42,34 / 42,62 / 65,48), rounded corners.
        val u = r / 36f
        val c = center
        val tri = Path().apply {
            moveTo(c.x - 6f * u, c.y - 14f * u)
            lineTo(c.x - 6f * u, c.y + 14f * u)
            lineTo(c.x + 17f * u, c.y)
            close()
        }
        drawPath(tri, Color.White, style = Fill)
        drawPath(tri, Color.White, style = Stroke(width = 4f * u, join = StrokeJoin.Round))
    }
}

/** One expanding, fading ring of glow, from the button's edge (75%) to the edge of the box. */
private fun DrawScope.pulse(t: Float, start: Float, strength: Float, half: Float) {
    val p = (t - start) / 0.55f
    if (p < 0f || p > 1f) return
    val eased = 1f - (1f - p) * (1f - p)
    val radius = half * (0.75f + 0.25f * eased)
    val a = strength * (1f - p)
    drawCircle(
        brush = Brush.radialGradient(
            0f to LfColors.Red.copy(alpha = a),
            0.8f to LfColors.Red.copy(alpha = a),
            1f to Color.Transparent,
            center = Offset(size.width / 2, size.height / 2),
            radius = radius,
        ),
        radius = radius,
    )
}

/** A short swell (0 -> 1 -> 0) starting at [start], used to make the button itself thump on each beat. */
private fun bump(t: Float, start: Float, length: Float = 0.14f): Float =
    if (t < start || t > start + length) 0f else sin(PI * (t - start) / length).toFloat()
