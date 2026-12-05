package app.viewonce.wifi.ui.screens

import app.viewonce.wifi.ui.components.SuccessBurst
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.viewonce.wifi.hotspot.HotspotConfig
import app.viewonce.wifi.session.HostState
import app.viewonce.wifi.session.SessionSummary
import app.viewonce.wifi.ui.MainViewModel
import app.viewonce.wifi.ui.SystemIntents
import app.viewonce.wifi.ui.formatBytes
import app.viewonce.wifi.ui.formatDuration
import app.viewonce.wifi.ui.components.CredentialField
import app.viewonce.wifi.ui.components.HeroButton
import app.viewonce.wifi.ui.components.NumberedStep
import app.viewonce.wifi.ui.components.StatTile
import app.viewonce.wifi.ui.theme.AppTheme
import app.viewonce.wifi.ui.theme.MonoCredential

private val SmallMono = MonoCredential.copy(fontSize = 20.sp)

// ---------------- Manual mode: set up ----------------

@Composable
fun ManualSetupScreen(vm: MainViewModel) {
    val host by vm.hostState.collectAsStateWithLifecycle()
    val live = host as? HostState.Live ?: return
    val s = live.session
    val context = LocalContext.current
    KeepScreenBright()
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            Spacer(Modifier.height(20.dp))
            Text("Set up the temporary network", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "Your phone needs you to change these two fields. It takes about 20 seconds. Your real password is never shown.",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                NumberedStep(1, "Open your hotspot settings.") {
                    OutlinedButton(onClick = { SystemIntents.openHotspotSettings(context) }, shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Rounded.OpenInNew, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Open hotspot settings")
                    }
                }
                NumberedStep(2, "Change the hotspot name to:") { CredentialField("Network", s.temp.ssid, SmallMono) }
                s.temp.passphrase?.let { p ->
                    NumberedStep(3, "Change the password to:") { CredentialField("Password", p, SmallMono) }
                }
                NumberedStep(4, "If your phone has “Maximum connections”, set it to ${s.guestLimit}.")
                NumberedStep(5, "Turn the hotspot on, then come back here.")
            }
            Spacer(Modifier.height(16.dp))
        }
        Surface(color = MaterialTheme.colorScheme.background, shadowElevation = 8.dp) {
            Column(Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp)) {
                HeroButton("DONE · START TIMER", Icons.Rounded.Timer, onClick = { vm.confirmManualSetup() })
                TextButton(onClick = { vm.endForEveryone() }, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
            }
        }
    }
}

// ---------------- Restored ----------------

@Composable
fun RestoredScreen(vm: MainViewModel) {
    val host by vm.hostState.collectAsStateWithLifecycle()
    val done = host as? HostState.Done ?: return
    val manual = done.manualRestore
    if (manual != null) ManualRestore(vm, done.summary, manual) else Restored(vm, done.summary, done.toggleHint)
}

@Composable
private fun SuccessMark(icon: ImageVector, color: Color) {
    SuccessBurst(color) {
        Box(
            Modifier.size(96.dp).clip(CircleShape)
                .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(color, color.copy(alpha = 0.7f)))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(54.dp))
        }
    }
}

@Composable
private fun Restored(vm: MainViewModel, summary: SessionSummary?, toggleHint: Boolean? = null) {
    val context = LocalContext.current
    val original by vm.original.collectAsStateWithLifecycle()
    val ssid = summary?.originalSsid ?: original?.ssid ?: "your hotspot"
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(40.dp))
            SuccessMark(Icons.Rounded.Check, AppTheme.extra.success)
            Spacer(Modifier.height(28.dp))
            Text("Temporary network destroyed", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            val off = vm.settings.collectAsStateWithLifecycle().value.turnOffHotspotOnEnd
            Text(
                if (off) "Your hotspot is off, with your own details back: “$ssid”" else "Your hotspot is back: “$ssid”",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (summary != null) {
                Spacer(Modifier.height(10.dp))
                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Text(
                        summary.reason.headline,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
                if (toggleHint != null) {
                    Spacer(Modifier.height(16.dp))
                    Surface(shape = RoundedCornerShape(20.dp), color = AppTheme.extra.warning.copy(alpha = 0.16f), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                if (toggleHint) "Turn your hotspot on" else "Turn your hotspot off",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                "Your own name and password are back. This phone doesn't let apps flip the hotspot switch, so please do it in quick settings.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = { SystemIntents.openHotspotSettings(context) }) { Text("Open hotspot settings") }
                        }
                    }
                }
                Spacer(Modifier.height(28.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    StatTile("Guests", "${summary.guests}", Modifier.weight(1f))
                    StatTile("Data used", if (summary.bytesKnown) formatBytes(summary.bytes) else "—", Modifier.weight(1f), footnote = if (summary.bytesKnown) "approx." else null)
                    StatTile("Duration", formatDuration(summary.durationMs.coerceAtLeast(0)), Modifier.weight(1f))
                }
                if (summary.guests > 0 && summary.bytesKnown && summary.bytes > 0) {
                    Spacer(Modifier.height(16.dp))
                    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Favorite, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Ask for a top-up?", style = MaterialTheme.typography.titleSmall)
                                Text("Send them a quick note with how much they used.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = {
                                SystemIntents.shareText(
                                    context,
                                    "Hi! You used about ${formatBytes(summary.bytes)} of my data just now. " +
                                        "A small airtime top-up or transfer would be really appreciated. Thanks!",
                                )
                            }) { Text("Send") }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        Column(Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp)) {
            HeroButton("SHARE AGAIN", Icons.Rounded.WifiTethering, onClick = { vm.dismiss() })
            TextButton(onClick = { vm.dismiss() }, modifier = Modifier.fillMaxWidth()) { Text("Done") }
        }
    }
}

@Composable
private fun ManualRestore(vm: MainViewModel, summary: SessionSummary?, original: HotspotConfig) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            Spacer(Modifier.height(28.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                SuccessMark(Icons.Rounded.SwapHoriz, AppTheme.extra.warning)
            }
            Spacer(Modifier.height(24.dp))
            Text(
                if (summary != null) "Time to switch back" else "Finish switching back",
                style = MaterialTheme.typography.headlineMedium,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Put your own hotspot details back so the temporary network stops working for guests.",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                NumberedStep(1, "Open your hotspot settings.") {
                    OutlinedButton(onClick = { SystemIntents.openHotspotSettings(context) }, shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Rounded.OpenInNew, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Open hotspot settings")
                    }
                }
                NumberedStep(2, "Change the name back to:") { CredentialField("Your network", original.ssid, SmallMono) }
                original.passphrase?.let { NumberedStep(3, "Change the password back to:") { CredentialField("Your password", it, SmallMono) } }
                NumberedStep(4, "Turn the hotspot off and on. Guests are disconnected and can't rejoin.")
            }
            Spacer(Modifier.height(16.dp))
        }
        Column(Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp)) {
            HeroButton("I'VE SWITCHED BACK", Icons.Rounded.Check, onClick = { vm.confirmManualRestore() })
        }
    }
}

// ---------------- Restore failed ----------------

@Composable
fun RestoreFailedScreen(vm: MainViewModel) {
    val host by vm.hostState.collectAsStateWithLifecycle()
    val failed = host as? HostState.RestoreFailed ?: return
    val context = LocalContext.current
    val original = failed.original
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            Spacer(Modifier.height(28.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                SuccessMark(Icons.Rounded.ErrorOutline, AppTheme.extra.danger)
            }
            Spacer(Modifier.height(24.dp))
            Text("We couldn't restore your hotspot automatically", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                Text(failed.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(12.dp))
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "Usually this means full control switched off (for example after a restart). Switch it back on and tap “Restore now”, or put the details back by hand:",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(20.dp))
            Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                NumberedStep(1, "Open your hotspot settings.") {
                    OutlinedButton(onClick = { SystemIntents.openHotspotSettings(context) }, shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Rounded.OpenInNew, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Open hotspot settings")
                    }
                }
                if (original != null) {
                    NumberedStep(2, "Set the name to:") { CredentialField("Your network", original.ssid, SmallMono) }
                    original.passphrase?.let { NumberedStep(3, "Set the password to:") { CredentialField("Your password", it, SmallMono) } }
                }
                NumberedStep(4, "Turn the hotspot off and on again.")
            }
            Spacer(Modifier.height(16.dp))
        }
        Column(Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp)) {
            HeroButton("RESTORE NOW", Icons.Rounded.Refresh, onClick = { vm.retryRestore() })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { vm.openSetup(); vm.runSetup() }) {
                    Icon(Icons.Rounded.SettingsBackupRestore, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Switch on full control")
                }
                TextButton(onClick = { vm.confirmManualRestore() }) { Text("I fixed it by hand") }
            }
        }
    }
}
