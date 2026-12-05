@file:OptIn(ExperimentalMaterial3Api::class)

package app.viewonce.wifi.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.viewonce.wifi.hotspot.BackendRegistry
import app.viewonce.wifi.hotspot.FakeBackend
import app.viewonce.wifi.hotspot.ManualBackend
import app.viewonce.wifi.hotspot.Security
import app.viewonce.wifi.hotspot.shizuku.ShizukuBackend
import app.viewonce.wifi.engine.EngineStarter
import app.viewonce.wifi.hotspot.shizuku.ShizukuStatus
import app.viewonce.wifi.ui.MainViewModel
import app.viewonce.wifi.ui.components.SectionLabel
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val status by vm.shizukuStatus.collectAsStateWithLifecycle()
    val original by vm.original.collectAsStateWithLifecycle()
    val diagnostics by vm.diagnostics.collectAsStateWithLifecycle()
    var editingHotspot by remember { mutableStateOf(false) }
    var showUsbHelp by remember { mutableStateOf(false) }
    val context = LocalContext.current

    if (editingHotspot) {
        EditHotspotDialog(vm) { editingHotspot = false }
    }
    if (showUsbHelp) {
        val pcCommand = remember {
            EngineStarter.writePcScript(context) ?: "adb shell sh /sdcard/Android/data/${context.packageName}/files/start.sh"
        }
        AlertDialog(
            onDismissRequest = { showUsbHelp = false },
            confirmButton = { TextButton(onClick = { showUsbHelp = false }) { Text("Got it") } },
            icon = { Icon(Icons.Rounded.Usb, null) },
            title = { Text("Start full control from a PC") },
            text = {
                Column {
                    Text("No Wi-Fi nearby? Turn on USB debugging, plug the phone into any computer with ADB, and run:")
                    Spacer(Modifier.height(12.dp))
                    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        SelectionContainer {
                            Text(
                                pcCommand,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Only needed after the phone restarts. A friend's hotspot for 10 seconds works too. (Using Shizuku instead? Start it the usual way.)")
                }
            },
        )
    }
    diagnostics?.let { text ->
        AlertDialog(
            onDismissRequest = vm::clearDiagnostics,
            confirmButton = { TextButton(onClick = vm::clearDiagnostics) { Text("Close") } },
            title = { Text("Full control diagnostics") },
            text = {
                SelectionContainer {
                    Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.verticalScroll(rememberScrollState()))
                }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = { IconButton(onClick = vm::closeSettings) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
        ) {
            SectionLabel("Your hotspot")
            Group {
                ListItem(
                    headlineContent = { Text(original?.ssid ?: "Not set") },
                    supportingContent = { Text("${original?.security?.label ?: "—"} · password stored encrypted") },
                    leadingContent = { Icon(Icons.Rounded.Lock, null, tint = MaterialTheme.colorScheme.primary) },
                    trailingContent = { Icon(Icons.Rounded.ChevronRight, null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickableRow { editingHotspot = true },
                )
            }

            SectionLabel("Control method")
            Group {
                BackendOption("Automatic", "Full control (recommended). Never changes your hotspot by hand", settings.backendPreference == BackendRegistry.AUTO) { vm.setBackend(BackendRegistry.AUTO) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                BackendOption("Full control", "Built-in helper, or Shizuku if you use it", settings.backendPreference == ShizukuBackend.ID, trailing = { ShizukuStatusPill(status) }) { vm.setBackend(ShizukuBackend.ID) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                BackendOption("Manual", "Last resort: you edit hotspot settings yourself", settings.backendPreference == ManualBackend.ID) { vm.setBackend(ManualBackend.ID) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                BackendOption("Demo", "Simulated guests, real hotspot untouched", settings.backendPreference == FakeBackend.ID) { vm.setBackend(FakeBackend.ID) }
            }
            if (status != ShizukuStatus.READY && settings.backendPreference != ManualBackend.ID && settings.backendPreference != FakeBackend.ID) {
                Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    Column(Modifier.padding(horizontal = 18.dp, vertical = 4.dp).padding(bottom = 14.dp)) {
                        ShizukuSetupGuide(vm, status)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showUsbHelp = true }) { Text("Start from a PC") }
                if (status == ShizukuStatus.READY) TextButton(onClick = vm::loadDiagnostics) {
                    Icon(Icons.Rounded.BugReport, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Diagnostics")
                }
            }

            Group {
                ToggleRow(
                    "Switch full control back on automatically",
                    "After your phone restarts, turn it back on once you're on Wi-Fi",
                    settings.autoStartShizuku,
                ) { vm.setAutoStartShizuku(it) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ListItem(
                    headlineContent = { Text("Set up or restart full control") },
                    supportingContent = { Text("Pairs with Wireless debugging and starts the built-in helper") },
                    leadingContent = { Icon(Icons.Rounded.AutoFixHigh, null, tint = MaterialTheme.colorScheme.primary) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickableRow { vm.openSetup() },
                )
            }

            SectionLabel("Temporary network")
            Group {
                var prefix by rememberSaveable { mutableStateOf(settings.ssidPrefix) }
                Column(Modifier.padding(16.dp)) {
                    OutlinedTextField(
                        value = prefix,
                        onValueChange = { v ->
                            prefix = v.take(24)
                            vm.updateSettings { it.copy(ssidPrefix = prefix.ifBlank { "ViewOnce" }) }
                        },
                        label = { Text("Network name prefix") },
                        supportingText = { Text("Guests see “${prefix.ifBlank { "ViewOnce" }}_4821”") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    )
                }
            }

            SectionLabel("Appearance")
            AppearanceSection(settings) { block -> vm.updateSettings(block) }

            SectionLabel("Guest network")
            Group {
                ToggleRow(
                    "Use 2.4 GHz for guests",
                    "Every phone can see it. Many budget phones can't see 5 GHz networks. Your own hotspot's band comes back afterwards",
                    settings.guestBand24,
                ) { v -> vm.updateSettings { it.copy(guestBand24 = v) } }
            }

            SectionLabel("When a session ends")
            Group {
                ToggleRow(
                    "Turn hotspot off when I end",
                    "End for everyone puts your own name and password back, then switches the hotspot off instead of on",
                    settings.turnOffHotspotOnEnd,
                ) { v -> vm.updateSettings { it.copy(turnOffHotspotOnEnd = v) } }
            }

            SectionLabel("Safety rules")
            Group {
                ToggleRow("Warn on data spikes", "More than ${settings.spikeThresholdMb} MB in 10 seconds", settings.spikeEnabled) { v -> vm.updateSettings { it.copy(spikeEnabled = v) } }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ToggleRow("End automatically on a spike", "Stops a guest starting a big download", settings.spikeAutoEnd, enabled = settings.spikeEnabled) { v -> vm.updateSettings { it.copy(spikeAutoEnd = v) } }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ToggleRow("End if nobody joins in 2 min", "Don't leave a network open by accident", settings.nobodyJoinedEnds) { v -> vm.updateSettings { it.copy(nobodyJoinedEnds = v) } }
            }

            SectionLabel("Emergency")
            Group {
                ListItem(
                    headlineContent = { Text("Restore my hotspot now") },
                    supportingContent = { Text("Puts your own name and password back if a session didn't finish") },
                    leadingContent = { Icon(Icons.Rounded.Restore, null, tint = MaterialTheme.colorScheme.error) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickableRow { vm.restoreNow() },
                )
            }
            Spacer(Modifier.height(24.dp))
            Text(
                "View-Once Wi-Fi · built for Mavuly Hackathon. Limits are approximate. " +
                    "To count app usage for the hackathon, the app sends an anonymous session ping to Mavuly while it's open " +
                    "(a random install ID only: no names, networks or passwords).",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Group(content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 4.dp)) { content() }
    }
}

private fun Modifier.clickableRow(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)

@Composable
private fun BackendOption(title: String, subtitle: String, selected: Boolean, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        leadingContent = { RadioButton(selected = selected, onClick = onClick) },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickableRow(onClick),
    )
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange, enabled = enabled) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickableRow { if (enabled) onChange(!checked) },
    )
}

@Composable
private fun EditHotspotDialog(vm: MainViewModel, onClose: () -> Unit) {
    val stored by vm.original.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var ssid by rememberSaveable { mutableStateOf(stored?.ssid ?: "") }
    var pass by rememberSaveable { mutableStateOf(stored?.passphrase ?: "") }
    var security by rememberSaveable { mutableStateOf(stored?.security ?: Security.WPA2) }
    var reading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val settings by vm.settings.collectAsStateWithLifecycle()

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column {
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Close") }
                }
                PermanentHotspotForm(
                    title = "Your permanent hotspot",
                    subtitle = "Enter it exactly as it is on your phone. This is what we restore after each session.",
                    ssid = ssid, onSsid = { ssid = it },
                    pass = pass, onPass = { pass = it },
                    security = security, onSecurity = { security = it },
                    reading = reading, readMessage = message,
                    onRead = if (settings.backendPreference != ManualBackend.ID) ({
                        scope.launch {
                            reading = true
                            val cfg = vm.readOriginalFromPhone()
                            reading = false
                            if (cfg != null) { ssid = cfg.ssid; pass = cfg.passphrase ?: ""; security = cfg.security; message = "Read from your phone." }
                            else message = "Couldn't read it automatically."
                        }
                        Unit
                    }) else null,
                    buttonText = "Save",
                    onSave = { vm.saveOriginal(ssid, pass, security); onClose() },
                )
            }
        }
    }
}
