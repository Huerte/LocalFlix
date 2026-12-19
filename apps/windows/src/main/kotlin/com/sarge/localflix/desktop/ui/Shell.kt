package com.sarge.localflix.desktop.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sarge.localflix.desktop.domain.DesktopUiState

enum class Page(val label: String) {
    HOME("Home"),
    POSTERS("Posters"),
    SETTINGS("Settings"),
}

/** Top bar (name, pages, sharing status) over the page. Problems that need a click show in a strip under the bar. */
@Composable
fun AppShell(
    state: DesktopUiState,
    page: Page,
    onPage: (Page) -> Unit,
    actions: AppActions,
    content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(LfColors.Bg)) {
        TopBar(state, page, onPage, actions)
        Hairline()
        Notices(state, actions)
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
    }
}

@Composable
private fun TopBar(state: DesktopUiState, page: Page, onPage: (Page) -> Unit, actions: AppActions) {
    Row(
        modifier = Modifier.fillMaxWidth().height(52.dp).padding(horizontal = LfSpace.xl),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BrandMark()
        Spacer(Modifier.width(10.dp))
        Text("LocalFlix", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(36.dp))
        Page.entries.forEach { p -> Tab(p.label, selected = p == page) { onPage(p) } }
        Spacer(Modifier.weight(1f))
        SharingStatus(state)
        Spacer(Modifier.width(LfSpace.lg))
        // Never red here: the red button belongs to the page below.
        when {
            state.running -> LfButton("Stop sharing", actions::stopSharing)
            state.hasFolder -> LfButton("Start sharing", actions::startSharing)
            else -> LfButton("Choose folder", actions::chooseMovieFolder)
        }
    }
}

/** The app's mark: a small red tile with a play triangle. */
@Composable
fun BrandMark(size: androidx.compose.ui.unit.Dp = 22.dp) {
    Canvas(Modifier.size(size)) {
        drawRoundRect(LfColors.Red, cornerRadius = CornerRadius(this.size.width * 0.24f))
        val w = this.size.width
        drawPath(
            Path().apply {
                moveTo(w * 0.38f, w * 0.27f)
                lineTo(w * 0.38f, w * 0.73f)
                lineTo(w * 0.75f, w * 0.5f)
                close()
            },
            Color.White,
        )
    }
}

@Composable
private fun Tab(label: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val fg by animateColorAsState(if (selected || hovered) LfColors.Text else LfColors.Dim, tween(120))
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .focusRing(focused)
            .hoverable(interaction)
            .focusable(interactionSource = interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interaction, indication = null, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 12.dp)
            .drawBehind {
                if (selected) {
                    val h = 2.dp.toPx()
                    drawRoundRect(LfColors.Red, topLeft = Offset(0f, size.height - h), size = Size(size.width, h), cornerRadius = CornerRadius(h))
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = fg, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
private fun SharingStatus(state: DesktopUiState) {
    val (dot, text) = when {
        state.running -> LfColors.Green to "Sharing"
        state.hasFolder -> LfColors.Faint to "Not sharing"
        else -> LfColors.Amber to "No movie folder yet"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(8.dp))
        Text(text, color = LfColors.Dim, fontSize = 13.sp)
        val address = state.primaryLanUrl?.removePrefix("http://")
        if (state.running && address != null) {
            Text("   $address", color = LfColors.Faint, fontSize = 12.5.sp, fontFamily = LfType.mono)
        }
    }
}

@Composable
private fun Notices(state: DesktopUiState, actions: AppActions) {
    state.error?.let { Strip(it, LfColors.Red) }
    if (state.running && !state.firewallOk) {
        Strip("Windows Firewall may stop your TV and phones from reaching this PC.", LfColors.Amber) {
            LfButton("Allow access", actions::allowThroughFirewall)
        }
    }
}

@Composable
private fun Strip(text: String, tone: Color, action: (@Composable () -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().background(tone.copy(alpha = 0.10f)).padding(horizontal = LfSpace.xl, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 3.dp, height = 16.dp).background(tone))
        Spacer(Modifier.width(LfSpace.md))
        Text(text, color = LfColors.Text, fontSize = 13.sp, modifier = Modifier.weight(1f))
        if (action != null) action()
    }
    Hairline()
}
