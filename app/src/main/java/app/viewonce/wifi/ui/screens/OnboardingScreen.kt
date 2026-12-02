@file:OptIn(ExperimentalMaterial3Api::class)

package app.viewonce.wifi.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.viewonce.wifi.hotspot.BackendRegistry
import app.viewonce.wifi.hotspot.FakeBackend
import app.viewonce.wifi.hotspot.ManualBackend
import app.viewonce.wifi.hotspot.Security
import app.viewonce.wifi.hotspot.shizuku.ShizukuStatus
import app.viewonce.wifi.ui.MainViewModel
import app.viewonce.wifi.ui.SystemIntents
import app.viewonce.wifi.ui.components.IconBadge
import app.viewonce.wifi.ui.components.NumberedStep
import app.viewonce.wifi.ui.components.SelectableCard
import app.viewonce.wifi.ui.components.StatusPill
import app.viewonce.wifi.ui.theme.AppTheme
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(vm: MainViewModel) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (step > 0) {
                IconButton(onClick = { step-- }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            } else Spacer(Modifier.size(48.dp))
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center) {
                repeat(3) { i ->
                    Box(
                        Modifier.padding(horizontal = 4.dp).height(6.dp).width(if (i == step) 28.dp else 10.dp)
                            .clip(CircleShape)
                            .background(if (i <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
                    )
                }
            }
            Spacer(Modifier.size(48.dp))
        }
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                slideInHorizontally { it * dir / 3 } togetherWith slideOutHorizontally { -it * dir / 3 }
            },
            label = "onboarding",
            modifier = Modifier.weight(1f),
        ) { s ->
            when (s) {
                0 -> WelcomeStep { step = 1 }
                1 -> AccessStep(vm) { step = 2 }
                else -> HotspotStep(vm) { vm.completeOnboarding() }
            }
        }
    }
}

@Composable
private fun WelcomeStep(onNext: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(24.dp))
            HeroIllustration()
            Spacer(Modifier.height(32.dp))
            Text(
                "Share your hotspot.\nKeep your password.",
                style = MaterialTheme.typography.headlineLarge,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "Like a view-once photo, but for Wi-Fi. Strangers get a temporary network that disappears when you're done.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(32.dp))
            FeatureRow(Icons.Rounded.QrCode2, "Guests scan a one-time QR", "A fresh name and password every time.")
            FeatureRow(Icons.Rounded.Timer, "You set the limits", "Minutes, megabytes and number of people.")
            FeatureRow(Icons.Rounded.Restore, "Your hotspot comes back", "Your own devices reconnect on their own. Guests can't.")
            Spacer(Modifier.height(16.dp))
        }
        Button(onClick = onNext, modifier = Modifier.fillMaxWidth().height(60.dp).padding(bottom = 4.dp), shape = RoundedCornerShape(20.dp)) {
            Text("Get started", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.width(8.dp))
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null)
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun HeroIllustration() {
    Box(Modifier.size(220.dp), contentAlignment = Alignment.Center) {
        app.viewonce.wifi.ui.components.SignalOrbHalo()
        app.viewonce.wifi.ui.components.BrandMark(size = 120.dp)
    }
}

@Composable
private fun FeatureRow(icon: ImageVector, title: String, body: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AccessStep(vm: MainViewModel, onNext: () -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val status by vm.shizukuStatus.collectAsStateWithLifecycle()
    val pref = settings.backendPreference
    val shizukuSelected = pref == BackendRegistry.AUTO || pref == "shizuku"

    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text("How should the app control your hotspot?", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "Android doesn't let normal apps change hotspot settings. Pick the option that fits your phone; you can change it later.",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(20.dp))

            SelectableCard(shizukuSelected, { vm.setBackend(BackendRegistry.AUTO) }, Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(Icons.Rounded.AdminPanelSettings)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Full control with Shizuku", style = MaterialTheme.typography.titleMedium)
                            Text("Recommended · no root", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                        ShizukuStatusPill(status)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "One tap does everything: new network, guest limit, kick a guest, auto-restore.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    AnimatedVisibility(shizukuSelected && status != ShizukuStatus.READY) {
                        ShizukuSetupGuide(vm, status)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            SelectableCard(pref == ManualBackend.ID, { vm.setBackend(ManualBackend.ID) }, Modifier.fillMaxWidth()) {
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(Icons.Rounded.PanTool, tint = MaterialTheme.colorScheme.secondary)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Manual mode", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Works on any phone. We give you the details to paste into hotspot settings and remind you to switch back.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            SelectableCard(pref == FakeBackend.ID, { vm.setBackend(FakeBackend.ID) }, Modifier.fillMaxWidth()) {
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(Icons.Rounded.Science, tint = AppTheme.extra.warning)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Demo mode", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Simulated guests. Doesn't touch your real hotspot. Great for trying the app.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        val canContinue = !shizukuSelected || status == ShizukuStatus.READY
        Button(
            onClick = { if (canContinue) onNext() else vm.setBackend(ManualBackend.ID).also { onNext() } },
            modifier = Modifier.fillMaxWidth().height(60.dp),
            shape = RoundedCornerShape(20.dp),
        ) {
            Text(if (canContinue) "Continue" else "Continue in manual mode for now", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
fun ShizukuStatusPill(status: ShizukuStatus) {
    val extra = AppTheme.extra
    when (status) {
        ShizukuStatus.READY -> StatusPill("Ready", extra.success)
        ShizukuStatus.NEEDS_PERMISSION -> StatusPill("Needs access", extra.warning)
        ShizukuStatus.TOO_OLD -> StatusPill("Update Shizuku", extra.danger)
        ShizukuStatus.NOT_INSTALLED_OR_STOPPED -> StatusPill("Not running", MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ShizukuSetupGuide(vm: MainViewModel, status: ShizukuStatus) {
    val context = LocalContext.current
    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (status == ShizukuStatus.NEEDS_PERMISSION) {
            Text("Shizuku is running. Allow View-Once Wi-Fi to use it:", style = MaterialTheme.typography.bodyMedium)
            // Goes through setup, which handles phones that hide Shizuku's pop-up (HyperOS/MIUI).
            Button(onClick = { vm.openSetup(); vm.runSetup() }, shape = RoundedCornerShape(14.dp)) {
                Icon(Icons.Rounded.Lock, null); Spacer(Modifier.width(8.dp)); Text("Allow access")
            }
            return@Column
        }
        Button(
            onClick = { vm.openSetup() },
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(16.dp),
        ) {
            Icon(Icons.Rounded.AutoFixHigh, null); Spacer(Modifier.width(10.dp))
            Text("Set up automatically", style = MaterialTheme.typography.titleSmall)
        }
        Text(
            "We pair with Wireless debugging and start Shizuku for you. You only type a 6-digit code once.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        var manual by remember { mutableStateOf(false) }
        TextButton(onClick = { manual = !manual }) { Text(if (manual) "Hide manual steps" else "Set up manually instead") }
        if (!manual) return@Column
        NumberedStep(1, "Install Shizuku (free) and open it.") {
            OutlinedButton(onClick = { SystemIntents.openShizuku(context) }, shape = RoundedCornerShape(14.dp)) {
                Icon(Icons.Rounded.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Get / open Shizuku")
            }
        }
        NumberedStep(2, "Connect to any Wi-Fi network. Wireless debugging needs one.")
        NumberedStep(3, "Developer options → Wireless debugging → On.") {
            TextButton(onClick = { SystemIntents.openDeveloperOptions(context) }) { Text("Open developer options") }
        }
        NumberedStep(4, "In Shizuku tap “Pair”, enter the pairing code, then tap “Start”.")
        NumberedStep(5, "Come back here and allow access.")
        Text(
            "After a reboot, open Shizuku and tap Start again. Have a PC? You can also start it over USB — see Settings → Help.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = { vm.refreshShizuku() }, shape = RoundedCornerShape(14.dp)) { Text("Check again") }
    }
}

@Composable
private fun HotspotStep(vm: MainViewModel, onDone: () -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val stored by vm.original.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf(false) }
    var readMessage by remember { mutableStateOf<String?>(null) }

    var ssid by rememberSaveable { mutableStateOf(stored?.ssid ?: "") }
    var pass by rememberSaveable { mutableStateOf(stored?.passphrase ?: "") }
    var security by rememberSaveable { mutableStateOf(stored?.security ?: Security.WPA2) }

    fun readFromPhone() = scope.launch {
        reading = true
        val cfg = vm.readOriginalFromPhone()
        reading = false
        if (cfg != null) {
            ssid = cfg.ssid; pass = cfg.passphrase ?: ""; security = cfg.security
            readMessage = "Read from your phone. Check it looks right."
        } else readMessage = "Couldn't read it automatically. Please type it in."
    }
    LaunchedEffect(settings.backendPreference) {
        if (ssid.isEmpty() && settings.backendPreference != ManualBackend.ID) readFromPhone()
    }

    PermanentHotspotForm(
        title = "Your permanent hotspot",
        subtitle = "We put this back after every session. It's encrypted on this phone and never shown to guests.",
        ssid = ssid, onSsid = { ssid = it },
        pass = pass, onPass = { pass = it },
        security = security, onSecurity = { security = it },
        reading = reading, readMessage = readMessage,
        onRead = if (settings.backendPreference != ManualBackend.ID) ({ readFromPhone(); Unit }) else null,
        buttonText = "Save and finish",
        onSave = { vm.saveOriginal(ssid, pass, security); onDone() },
    )
}

@Composable
fun PermanentHotspotForm(
    title: String,
    subtitle: String,
    ssid: String, onSsid: (String) -> Unit,
    pass: String, onPass: (String) -> Unit,
    security: Security, onSecurity: (Security) -> Unit,
    reading: Boolean,
    readMessage: String?,
    onRead: (() -> Unit)?,
    buttonText: String,
    onSave: () -> Unit,
) {
    var showPass by remember { mutableStateOf(false) }
    var generatedSomething by remember { mutableStateOf(false) }
    val generator = remember { app.viewonce.wifi.session.CredentialGenerator() }
    val passOk =security == Security.OPEN || pass.length in 8..63
    val valid = ssid.isNotBlank() && passOk
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(20.dp))
            if (onRead != null) {
                OutlinedButton(onClick = onRead, enabled = !reading, shape = RoundedCornerShape(14.dp)) {
                    Icon(Icons.Rounded.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(if (reading) "Reading…" else "Read from this phone")
                }
                readMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                }
                Spacer(Modifier.height(16.dp))
            }
            OutlinedTextField(
                value = ssid, onValueChange = onSsid,
                label = { Text("Hotspot name") },
                singleLine = true,
                trailingIcon = {
                    IconButton(onClick = { onSsid(generator.friendlyName()); generatedSomething = true }) {
                        Icon(Icons.Rounded.AutoAwesome, "Generate a name")
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text("Security", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            val options = listOf(Security.WPA2, Security.WPA3_TRANSITION, Security.WPA3, Security.OPEN)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                options.forEachIndexed { i, opt ->
                    SegmentedButton(
                        selected = security == opt,
                        onClick = { onSecurity(opt) },
                        shape = SegmentedButtonDefaults.itemShape(i, options.size),
                    ) { Text(opt.label, maxLines = 1) }
                }
            }
            Spacer(Modifier.height(12.dp))
            if (security != Security.OPEN) {
                OutlinedTextField(
                    value = pass, onValueChange = onPass,
                    label = { Text("Hotspot password") },
                    singleLine = true,
                    isError = pass.isNotEmpty() && !passOk,
                    supportingText = { Text("8–63 characters, exactly as on your phone") },
                    visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        Row {
                            IconButton(onClick = { onPass(generator.password(12)); showPass = true; generatedSomething = true }) {
                                Icon(Icons.Rounded.AutoAwesome, "Generate a password")
                            }
                            IconButton(onClick = { showPass = !showPass }) {
                                Icon(if (showPass) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, "Show password")
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                )
            }
            if (generatedSomething) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AppTheme.extra.warning.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                ) {
                    Text(
                        "New details become your hotspot's own name and password after your first share. " +
                            "Your own devices will need them once, so note them down.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "Stored with Android Keystore encryption",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(16.dp))
        }
        Button(
            onClick = onSave, enabled = valid,
            modifier = Modifier.fillMaxWidth().height(60.dp),
            shape = RoundedCornerShape(20.dp),
        ) { Text(buttonText, style = MaterialTheme.typography.titleMedium) }
        Spacer(Modifier.height(12.dp))
    }
}
