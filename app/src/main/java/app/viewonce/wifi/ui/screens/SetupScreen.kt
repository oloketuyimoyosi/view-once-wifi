package app.viewonce.wifi.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Cable
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.viewonce.wifi.setup.SetupState
import app.viewonce.wifi.ui.MainViewModel
import app.viewonce.wifi.ui.SystemIntents
import app.viewonce.wifi.ui.components.HeroButton
import app.viewonce.wifi.ui.components.IconBadge
import app.viewonce.wifi.ui.components.NumberedStep
import app.viewonce.wifi.ui.theme.AppTheme

/** One-tap setup of full control (built-in helper). Everything automatic except typing the pairing code once. */
@Composable
fun SetupScreen(vm: MainViewModel) {
    val state by vm.setupState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    BackHandler { vm.closeSetup() }

    // The pairing code is typed into a notification, so notifications must be allowed first.
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) SystemIntents.openNotificationSettings(context)
        vm.runSetup()
    }
    val startSetup: () -> Unit = {
        val needsNotif = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsNotif) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.runSetup()
    }

    // Open the Wireless debugging screen for the user the first time pairing is needed.
    var openedWirelessDebugging by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state is SetupState.WaitingForPairingCode) {
        if (state is SetupState.WaitingForPairingCode && !openedWirelessDebugging) {
            openedWirelessDebugging = true
            SystemIntents.openWirelessDebugging(context)
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = vm::closeSetup) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("Set up full control", style = MaterialTheme.typography.titleLarge)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            AnimatedContent(state, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "setup") { s ->
                when (s) {
                    SetupState.Idle -> Intro()
                    is SetupState.Working -> Working(s.step)
                    SetupState.NeedsDeveloperOptions -> Blocker(
                        Icons.Rounded.PhoneAndroid, "Turn on Developer options",
                        "Open About phone and tap “Build number” (Xiaomi: “OS version”, Samsung: Software information → Build number) 7 times until it says you're a developer. Then come back.",
                        "Open About phone",
                    ) { SystemIntents.openAboutPhone(context) }
                    SetupState.NeedsShizukuApp -> Blocker(
                        Icons.Rounded.Download, "Install Shizuku (free)",
                        "Shizuku is the small free app that gives View-Once Wi-Fi permission to control your hotspot, without root.",
                        "Get Shizuku",
                    ) { SystemIntents.openShizuku(context) }
                    SetupState.NeedsWifi -> NoWifiOptions(onWifi = { SystemIntents.openWifiSettings(context) })
                    SetupState.NeedsWirelessDebugging -> WirelessDebuggingOff(
                        onOpen = { SystemIntents.openWirelessDebugging(context) },
                        onPairAgain = vm::pairAgain,
                    )
                    is SetupState.WaitingForPairingCode -> Pairing(s, onOpen = { SystemIntents.openWirelessDebugging(context) }, onCode = vm::submitPairingCode)
                    is SetupState.NeedsShizukuPermission -> AllowInShizuku(
                        s.xiaomi,
                        onOpenShizuku = { SystemIntents.openShizuku(context) },
                        onPopups = { SystemIntents.openShizukuPopupPermission(context) },
                        onAskAgain = vm::askShizuku,
                    )
                    is SetupState.Done -> Finished(s.message)
                    is SetupState.Failed -> Problem(s.message)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
            when (state) {
                SetupState.Idle -> HeroButton("SET UP AUTOMATICALLY", Icons.Rounded.AutoFixHigh, onClick = startSetup)
                is SetupState.Done -> HeroButton("CONTINUE", Icons.Rounded.CheckCircle, onClick = vm::closeSetup)
                is SetupState.Working, is SetupState.WaitingForPairingCode, is SetupState.NeedsShizukuPermission,
                SetupState.NeedsWirelessDebugging ->
                    TextButton(onClick = vm::cancelSetup, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
                else -> HeroButton("TRY AGAIN", Icons.Rounded.Refresh, onClick = startSetup)
            }
        }
    }
}

@Composable
private fun Intro() {
    Column {
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            IconBadge(Icons.Rounded.AutoFixHigh, size = 96.dp)
        }
        Spacer(Modifier.height(20.dp))
        Text("One tap, and we do the rest", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Text(
            "We connect to your phone's Wireless debugging and start View-Once Wi-Fi's built-in helper. No other app to install. The only thing you do is type a 6-digit code once.",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(24.dp))
        CheckRow(Icons.Rounded.PhoneAndroid, "Developer options on", "We'll show you how if not")
        CheckRow(Icons.Rounded.Wifi, "Connected to Wi-Fi", "Needed once for Wireless debugging")
        CheckRow(Icons.Rounded.Key, "Type the pairing code once", "After a restart, full control comes back on its own")
        CheckRow(Icons.Rounded.Usb, "USB debugging on", "Keeps full control running when Wi-Fi is off. On many phones it stops without it")
    }
}

@Composable
private fun CheckRow(icon: ImageVector, title: String, body: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon, size = 40.dp)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Working(step: String) {
    Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(Modifier.size(56.dp), strokeWidth = 5.dp)
        Spacer(Modifier.height(24.dp))
        Text("$step…", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text("This takes a few seconds.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AllowInShizuku(xiaomi: Boolean, onOpenShizuku: () -> Unit, onPopups: () -> Unit, onAskAgain: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            IconBadge(Icons.Rounded.Key, tint = AppTheme.extra.warning, size = 88.dp)
        }
        Spacer(Modifier.height(16.dp))
        Text("Allow View-Once Wi-Fi in Shizuku", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(6.dp))
        Text(
            if (xiaomi) "Shizuku is running, but your phone hid its “Allow” pop-up (Xiaomi/Redmi phones do this). Two taps fix it:"
            else "Shizuku is running, but its “Allow” pop-up didn't show. Two taps fix it:",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(18.dp))
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            NumberedStep(1, "Open Shizuku and tap “Authorized applications” (or “Manage apps”). Switch on View-Once Wi-Fi.") {
                Button(onClick = onOpenShizuku, shape = RoundedCornerShape(14.dp)) { Text("Open Shizuku") }
            }
            NumberedStep(2, "Come back here. Setup carries on by itself as soon as access is on.")
        }
        Spacer(Modifier.height(20.dp))
        Text("Prefer the pop-up?", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(
            if (xiaomi) "Allow Shizuku to “Display pop-up windows while running in the background”, then ask again."
            else "Ask Shizuku to show it again.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (xiaomi) OutlinedButton(onClick = onPopups, shape = RoundedCornerShape(14.dp)) { Text("Allow pop-ups") }
            OutlinedButton(onClick = onAskAgain, shape = RoundedCornerShape(14.dp)) { Text("Ask again") }
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text("Waiting for access…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Blocker(icon: ImageVector, title: String, body: String, action: String, onAction: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        IconBadge(icon, tint = AppTheme.extra.warning, size = 88.dp)
        Spacer(Modifier.height(20.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        OutlinedButton(onClick = onAction, shape = RoundedCornerShape(16.dp)) { Text(action) }
        Spacer(Modifier.height(8.dp))
        Text("Then tap Try again below.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Already paired: only Wireless debugging needs switching on again. No code. */
@Composable
private fun WirelessDebuggingOff(onOpen: () -> Unit, onPairAgain: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            IconBadge(Icons.Rounded.Wifi, tint = AppTheme.extra.warning, size = 88.dp)
        }
        Spacer(Modifier.height(16.dp))
        Text("Switch Wireless debugging back on", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(6.dp))
        Text(
            "You're already paired, so no code is needed. Your phone switches Wireless debugging off whenever Wi-Fi drops. Switch it on again and setup carries on by itself.",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(18.dp))
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            NumberedStep(1, "Make sure you're on Wi-Fi.")
            NumberedStep(2, "Open Wireless debugging and switch it on. If it's already on, switch it off and on again.") {
                OutlinedButton(onClick = onOpen, shape = RoundedCornerShape(14.dp)) { Text("Open Wireless debugging") }
            }
            NumberedStep(3, "Come back here. There's no need to tap anything else.")
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text("Looking for Wireless debugging…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(20.dp))
        Text(
            "Removed View-Once Wi-Fi from “Paired devices”? Then pair again with a new code.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onPairAgain) { Text("Pair again with a code") }
    }
}

/** Shown when USB debugging is off: on many phones full control then stops whenever Wi-Fi goes off. */
@Composable
private fun UsbDebuggingTip() {
    val context = LocalContext.current
    val usbOn = remember {
        android.provider.Settings.Global.getInt(context.contentResolver, android.provider.Settings.Global.ADB_ENABLED, 0) == 1
    }
    if (usbOn) return
    Surface(shape = RoundedCornerShape(20.dp), color = AppTheme.extra.warning.copy(alpha = 0.14f), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Turn on USB debugging too", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                "On many phones (Xiaomi, Redmi, Tecno and others), full control stops when Wi-Fi goes off unless USB debugging is on. " +
                    "It's in Developer options, just above Wireless debugging. Android shows a warning when you switch it on; that's normal. " +
                    "Some banking apps won't open while it's on. Switch it off when you need them, and full control comes back by itself the next time you're on Wi-Fi.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = { SystemIntents.openDeveloperOptions(context) }, shape = RoundedCornerShape(14.dp)) {
                Text("Open Developer options")
            }
        }
    }
}

@Composable
private fun Pairing(s: SetupState.WaitingForPairingCode, onOpen: () -> Unit, onCode: (String) -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    Column {
        Text("Pair once with a code", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(6.dp))
        Text(
            "We opened Developer options for you. Do these steps there:",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            NumberedStep(1, "Switch on “USB debugging” and accept Android's warning. On many phones, full control stops whenever Wi-Fi goes off unless it's on.")
            NumberedStep(2, "Tap “Wireless debugging” and switch it on.") {
                OutlinedButton(onClick = onOpen, shape = RoundedCornerShape(14.dp)) { Text("Open Wireless debugging") }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Can't see it? Scroll to the “Debugging” section, under USB debugging (Pixel, Samsung). It only appears on Android 11 or newer and only works while you're on Wi-Fi.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            NumberedStep(3, "Tap “Pair device with pairing code”. A box with a 6-digit code appears. Keep it open.")
            NumberedStep(4, "Pull down your notifications and type the code into “Enter the Wireless debugging code” from View-Once Wi-Fi.") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.NotificationsActive, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("No need to come back here: it pairs from the notification.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(10.dp).clip(CircleShape)
                        .background(if (s.portFound) AppTheme.extra.success else MaterialTheme.colorScheme.outline)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    if (s.portFound) "Pairing box found. Enter the code now." else "Waiting for the “Pair device with pairing code” box…",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        s.error?.let {
            Spacer(Modifier.height(10.dp))
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                Text(it, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
        Spacer(Modifier.height(18.dp))
        Text("Or type it here (handy in split screen):", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = code,
                onValueChange = { code = it.filter(Char::isDigit).take(6) },
                placeholder = { Text("123456") },
                singleLine = true,
                textStyle = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace, letterSpacing = 6.sp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onCode(code) }),
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
            )
            Spacer(Modifier.width(10.dp))
            Button(onClick = { onCode(code) }, enabled = code.length == 6, shape = RoundedCornerShape(14.dp), modifier = Modifier.height(56.dp)) {
                Text("Pair")
            }
        }
    }
}

@Composable
private fun Finished(message: String) {
    Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        IconBadge(Icons.Rounded.CheckCircle, tint = AppTheme.extra.success, size = 104.dp)
        Spacer(Modifier.height(20.dp))
        Text("You're all set", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text(message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(
            "Full control keeps working on mobile data until your phone restarts, as long as USB debugging stays on. If it stops, it comes back by itself the next time you're on any Wi-Fi.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        UsbDebuggingTip()
        Spacer(Modifier.height(12.dp))
        KeepAliveTip()
    }
}

/** Stop the phone's battery manager (MIUI, HyperOS, HiOS…) from closing the app mid-session. */
@Composable
fun KeepAliveTip() {
    val context = LocalContext.current
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Keep View-Once Wi-Fi running", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                "In App info: turn Autostart on (Xiaomi, Tecno, itel, Infinix) and set Battery to “No restrictions”, so sessions end on time even with the screen off.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = { SystemIntents.openAppInfo(context) }, shape = RoundedCornerShape(14.dp)) {
                Text("Open App info")
            }
        }
    }
}

/** Every way through the "needs Wi-Fi" step, from easiest to most hands-on. */
@Composable
private fun NoWifiOptions(onWifi: () -> Unit) {
    Column {
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            IconBadge(Icons.Rounded.Wifi, tint = AppTheme.extra.warning, size = 88.dp)
        }
        Spacer(Modifier.height(16.dp))
        Text("Join any Wi-Fi for a few seconds", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Text(
            "Android only allows starting the helper over Wi-Fi. It's needed for about 10 seconds, only after a restart. After that, it keeps working on mobile data as long as USB debugging is on.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            WayRow(Icons.Rounded.PhoneAndroid, "A friend's hotspot", "Ask anyone nearby to turn on their hotspot for 10 seconds. It doesn't need internet.")
            WayRow(Icons.Rounded.Wifi, "Any Wi-Fi at all", "Home, school, office, even an old router with no internet or SIM.")
            WayRow(Icons.Rounded.Usb, "A computer + USB cable", "Turn on USB debugging, then run on the PC: adb shell sh /sdcard/Android/data/app.viewonce.wifi/files/start.sh")
            WayRow(Icons.Rounded.Cable, "Another Android phone", "With a USB OTG cable and a free ADB app (e.g. Bugjaeger), it acts like the PC.")
        }
        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onWifi, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Text("Open Wi-Fi settings")
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Once you're connected, tap Try again. Or just close this: it restarts by itself the next time you're on Wi-Fi.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun WayRow(icon: ImageVector, title: String, body: String) {
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Problem(message: String) {
    Column(Modifier.fillMaxWidth().padding(top = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        IconBadge(Icons.Rounded.ErrorOutline, tint = AppTheme.extra.danger, size = 88.dp)
        Spacer(Modifier.height(20.dp))
        Text("Not quite", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** Small banner for the Ready screen when full control is off (e.g. after a reboot). */
@Composable
fun ShizukuStoppedBanner(onStart: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = AppTheme.extra.warning.copy(alpha = 0.14f), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Full control is off", style = MaterialTheme.typography.titleSmall)
                Text("Needed to share. One tap switches it back on.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(onClick = onStart, shape = RoundedCornerShape(14.dp)) { Text("Set up") }
        }
    }
}
