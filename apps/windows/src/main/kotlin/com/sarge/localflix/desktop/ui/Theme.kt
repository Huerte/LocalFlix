package com.sarge.localflix.desktop.ui

import androidx.compose.ui.unit.sp
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.Typography
import androidx.compose.material.darkColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.io.File

/**
 * The look of the Windows app, in one place.
 *
 * Rules the screens follow (keep them when adding UI):
 * - Red is for the one main action on a screen and for switches that are on. "You are here" is a soft grey pill.
 * - No coloured underlines or side bars on tabs, fields, notices or focused items. Focus is a white outline.
 * - No boxes around every group. Separate things with space and thin lines (Hairline).
 * - Text does the work. Icons only where a word would be worse (close, previous, next).
 * - Corners: 6 dp for buttons, fields and posters; 8 dp for panels.
 */
object LfColors {
    val Bg = Color(0xFF0A0C10)
    val Panel = Color(0xFF111319)
    val Raised = Color(0xFF181B23)
    val Hover = Color(0xFF1F232D)
    val Skeleton = Color(0xFF2C323D)
    val Line = Color(0xFF22262F)
    val Text = Color(0xFFECEEF3)
    val Dim = Color(0xFF8C94A6)
    val Faint = Color(0xFF5D6476)
    val Red = Color(0xFFE50914)
    val RedHover = Color(0xFFFF2530)
    val Green = Color(0xFF3DDC84)
    val Amber = Color(0xFFF5A524)
    val Focus = Color(0xFFFFFFFF)
}

object LfSpace {
    val xs: Dp = 4.dp
    val sm: Dp = 8.dp
    val md: Dp = 12.dp
    val lg: Dp = 16.dp
    val xl: Dp = 24.dp
    val xxl: Dp = 32.dp
    val page: Dp = 40.dp
}

object LfType {
    /** Segoe UI, the Windows system font, with its real semibold and bold cuts. Falls back to the default font elsewhere. */
    val family: FontFamily = run {
        val dir = File(System.getenv("WINDIR") ?: "C:/Windows", "Fonts")
        val files = listOf(
            "segoeui.ttf" to FontWeight.Normal,
            "seguisb.ttf" to FontWeight.SemiBold,
            "segoeuib.ttf" to FontWeight.Bold,
        ).map { (name, weight) -> File(dir, name) to weight }
        if (files.all { it.first.isFile }) FontFamily(files.map { (f, w) -> Font(f, w) }) else FontFamily.Default
    }

    /** Cascadia Mono or Consolas for addresses and folder paths. */
    val mono: FontFamily = run {
        val dir = File(System.getenv("WINDIR") ?: "C:/Windows", "Fonts")
        listOf("CascadiaMono.ttf", "consola.ttf").map { File(dir, it) }.firstOrNull { it.isFile }
            ?.let { FontFamily(Font(it, FontWeight.Normal)) } ?: FontFamily.Monospace
    }
}

/** Whether the last thing the user did was press a key (Tab, arrows) rather than use the mouse. Focus outlines show only then. */
object LfInput {
    var keyboard by mutableStateOf(false)
}

private val navigationKeys = setOf(Key.Tab, Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.Spacebar, Key.Enter)

@Composable
fun LocalFlixTheme(content: @Composable () -> Unit) {
    val colors = darkColors(
        primary = LfColors.Red,
        primaryVariant = LfColors.RedHover,
        secondary = LfColors.Green,
        background = LfColors.Bg,
        surface = LfColors.Panel,
        error = LfColors.Red,
        onPrimary = Color.White,
        onBackground = LfColors.Text,
        onSurface = LfColors.Text,
    )
    val typography = Typography(defaultFontFamily = LfType.family).let {
        // Material gives body text a fixed 24 sp line and wide letters. Small labels then sit low in buttons and beside icons.
        it.copy(body1 = TextStyle(fontFamily = LfType.family, color = LfColors.Text, fontSize = 14.sp))
    }
    MaterialTheme(colors = colors, typography = typography) {
        Surface(
            color = LfColors.Bg,
            contentColor = LfColors.Text,
            modifier = Modifier
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && ev.key in navigationKeys) LfInput.keyboard = true
                    false
                }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            if (e.type == PointerEventType.Press) LfInput.keyboard = false
                        }
                    }
                },
            content = content,
        )
    }
}
