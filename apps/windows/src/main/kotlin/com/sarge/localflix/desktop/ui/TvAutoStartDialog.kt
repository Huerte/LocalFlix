package com.sarge.localflix.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sarge.localflix.desktop.platform.DesktopConfigStore
import com.sarge.localflix.desktop.platform.LanNeighbor
import com.sarge.localflix.desktop.platform.TvPresenceMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun TvAutoStartDialog(
    config: DesktopConfigStore,
    onSave: (Boolean, List<String>, List<String>, String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(config.tvAutoStartEnabled) }
    var ssidText by remember { mutableStateOf(config.homeSsids.joinToString(", ")) }
    var gwMacText by remember { mutableStateOf(config.homeGatewayMacs.joinToString(", ")) }
    var tvIp by remember { mutableStateOf(config.tvIp) }
    var tvMac by remember { mutableStateOf(config.tvMac) }
    var neighbors by remember { mutableStateOf<List<LanNeighbor>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val snap = withContext(Dispatchers.IO) { TvPresenceMonitor.detectCurrentNetwork() }
        if (ssidText.isBlank() && snap.ssids.isNotEmpty()) ssidText = snap.ssids.joinToString(", ")
        if (gwMacText.isBlank() && snap.gatewayMac.isNotEmpty()) gwMacText = snap.gatewayMac
        neighbors = withContext(Dispatchers.IO) { TvPresenceMonitor.discoverNeighbors(sweepFirst = false) }
    }

    LfDialog("Start with the TV", width = 540.dp, height = 580.dp, onDismiss = onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Start sharing when the TV joins your home Wi-Fi", fontSize = 14.sp)
                Text("Only at home. Stops about 2 minutes after the TV turns off.", fontSize = 12.5.sp, color = LfColors.Dim)
            }
            LfToggle(enabled, { enabled = it }, "Start sharing when the TV turns on")
        }
        Hairline()

        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Field("Home Wi-Fi name") { LfTextField(ssidText, { ssidText = it }, "Leave empty on a cable connection if the router is set", Modifier.fillMaxWidth()) }
            Field("Home router address (MAC), so a public Wi-Fi with the same name is ignored") {
                LfTextField(gwMacText, { gwMacText = it }, "aa-bb-cc-dd-ee-ff", Modifier.fillMaxWidth(), mono = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(LfSpace.md)) {
                Column(Modifier.weight(1f)) { Field("TV IP address") { LfTextField(tvIp, { tvIp = it }, "192.168.1.50", Modifier.fillMaxWidth(), mono = true) } }
                Column(Modifier.weight(1f)) { Field("TV MAC (if its IP changes)") { LfTextField(tvMac, { tvMac = it }, "11-22-33-44-55-66", Modifier.fillMaxWidth(), mono = true) } }
            }

            Spacer(Modifier.height(LfSpace.sm))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("Devices on your network. Click your TV.", fontSize = 12.5.sp, color = LfColors.Dim, modifier = Modifier.weight(1f))
                LfButton(if (scanning) "Scanning..." else "Scan again", {
                    if (!scanning) {
                        scanning = true
                        scope.launch {
                            neighbors = withContext(Dispatchers.IO) { TvPresenceMonitor.discoverNeighbors(sweepFirst = true) }
                            scanning = false
                        }
                    }
                }, style = LfButtonStyle.Quiet)
            }
            if (neighbors.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().heightIn(max = 140.dp).clip(RoundedCornerShape(6.dp)).background(LfColors.Panel).verticalScroll(rememberScrollState())) {
                    neighbors.forEach { n ->
                        val picked = n.ip == tvIp.trim()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (picked) LfColors.Hover else LfColors.Panel)
                                .clickable { tvIp = n.ip; tvMac = n.mac }
                                .padding(horizontal = LfSpace.md, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(n.ip, fontSize = 13.sp, fontFamily = LfType.mono, color = if (picked) LfColors.Text else LfColors.Dim)
                            Text(n.mac, fontSize = 13.sp, fontFamily = LfType.mono, color = LfColors.Faint)
                        }
                    }
                }
            }
        }

        LfDialogButtons {
            LfButton("Cancel", onDismiss)
            LfButton("Save", {
                val ssids = ssidText.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                val gws = gwMacText.split(',').map { TvPresenceMonitor.normalizeMac(it) }.filter { it.isNotEmpty() }
                onSave(enabled, ssids, gws, tvIp.trim(), TvPresenceMonitor.normalizeMac(tvMac))
            }, style = LfButtonStyle.Primary)
        }
    }
}

@Composable
private fun Field(label: String, field: @Composable () -> Unit) {
    Spacer(Modifier.height(4.dp))
    Text(label, fontSize = 12.5.sp, color = LfColors.Dim)
    Spacer(Modifier.height(2.dp))
    field()
}
