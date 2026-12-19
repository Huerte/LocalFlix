package com.sarge.localflix.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun <T> ChunkedCandidateGrid(
    items: List<T>,
    columns: Int,
    aspect: Float,
    imageUrl: (T) -> String,
    caption: (T) -> String,
    onPick: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(LfSpace.md)) {
        for (rowItems in items.chunked(columns)) {
            Row(horizontalArrangement = Arrangement.spacedBy(LfSpace.md), modifier = Modifier.fillMaxWidth()) {
                for (i in 0 until columns) {
                    val item = rowItems.getOrNull(i)
                    if (item == null) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        val interaction = remember { MutableInteractionSource() }
                        val hovered by interaction.collectIsHoveredAsState()
                        val focused by interaction.collectIsFocusedAsState()
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .hoverable(interaction)
                                .focusable(interactionSource = interaction)
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable(interactionSource = interaction, indication = null, role = Role.Button) { onPick(item) },
                        ) {
                            RemotePosterImage(
                                url = imageUrl(item),
                                contentDescription = caption(item),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(aspect)
                                    .focusRing(focused)
                                    .then(if (hovered) Modifier.border(2.dp, LfColors.Text, RoundedCornerShape(6.dp)) else Modifier),
                            )
                            val cap = caption(item)
                            if (cap.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Text(cap, fontSize = 11.sp, color = if (hovered) LfColors.Dim else LfColors.Faint, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

