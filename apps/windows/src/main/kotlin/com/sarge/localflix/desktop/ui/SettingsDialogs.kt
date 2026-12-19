package com.sarge.localflix.desktop.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sarge.localflix.core.domain.BrandLinks

@Composable
fun TmdbKeyDialog(initialKey: String, onSave: (String?) -> Unit, onDismiss: () -> Unit, openUrl: (String) -> Unit) {
    var value by remember { mutableStateOf(initialKey) }
    LfDialog("TMDB key", height = 280.dp, onDismiss = onDismiss) {
        Text(
            "Optional. A free TMDB key adds more choices to the poster picker. It is kept only on this PC.",
            color = LfColors.Dim, fontSize = 13.5.sp, lineHeight = 19.sp,
        )
        LfTextField(value, { value = it }, "Paste your TMDB key", Modifier.fillMaxWidth(), mono = true)
        Spacer(Modifier.weight(1f))
        LfDialogButtons {
            LfButton("Get a free key", { openUrl(BrandLinks.TMDB_KEY) }, style = LfButtonStyle.Quiet)
            Spacer(Modifier.weight(1f))
            LfButton("Cancel", onDismiss)
            LfButton("Save", { onSave(value.trim().ifEmpty { null }) }, style = LfButtonStyle.Primary)
        }
    }
}

@Composable
fun PortDialog(initialPort: Int, onSave: (Int) -> Unit, onDismiss: () -> Unit) {
    var value by remember { mutableStateOf(initialPort.toString()) }
    var error by remember { mutableStateOf<String?>(null) }
    LfDialog("Port", width = 400.dp, height = 260.dp, onDismiss = onDismiss) {
        Text("A number from 1024 to 65535. Leave it at 8080 unless another program uses that.", color = LfColors.Dim, fontSize = 13.5.sp, lineHeight = 19.sp)
        LfTextField(value, { value = it; error = null }, "8080", Modifier.fillMaxWidth(), mono = true)
        error?.let { Text(it, color = LfColors.Red, fontSize = 13.sp) }
        Spacer(Modifier.weight(1f))
        LfDialogButtons {
            LfButton("Cancel", onDismiss)
            LfButton("Save", {
                val p = value.trim().toIntOrNull()
                if (p == null || p !in 1024..65535) error = "Type a number from 1024 to 65535." else onSave(p)
            }, style = LfButtonStyle.Primary)
        }
    }
}
