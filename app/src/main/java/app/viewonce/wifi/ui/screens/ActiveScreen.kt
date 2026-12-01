package app.viewonce.wifi.ui.screens

import androidx.compose.material.icons.automirrored.rounded.Undo
import app.viewonce.wifi.ui.components.StatusBarBackdrop
import android.app.Activity
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.material.icons.rounded.Bolt
import app.viewonce.wifi.ui.components.HeroBackground
import app.viewonce.wifi.ui.components.LiveDot
import app.viewonce.wifi.ui.components.scanBorder
import app.viewonce.wifi.ui.components.enterRise
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreTime
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.viewonce.wifi.hotspot.Capability
import app.viewonce.wifi.session.Guest
import app.viewonce.wifi.session.GuestStatus
import app.viewonce.wifi.session.HostEvent
import app.viewonce.wifi.session.HostState
import app.viewonce.wifi.session.Presets
import app.viewonce.wifi.session.SessionState
import app.viewonce.wifi.session.WifiQr
import app.viewonce.wifi.ui.MainViewModel
import app.viewonce.wifi.ui.formatBytes
import app.viewonce.wifi.ui.formatClock
import app.viewonce.wifi.ui.plural
import app.viewonce.wifi.ui.components.CredentialField
import app.viewonce.wifi.ui.components.HeroButton
import app.viewonce.wifi.ui.components.ProgressRing
import app.viewonce.wifi.ui.components.QrCode
import app.viewonce.wifi.ui.components.SectionLabel
import app.viewonce.wifi.ui.components.StatusPill
import app.viewonce.wifi.ui.theme.AppTheme
import app.viewonce.wifi.ui.theme.MonoCredential
import kotlinx.coroutines.delay

/** Keeps the screen on and at full brightness while the QR is visible. */
@Composable
fun KeepScreenBright() {
    val activity = LocalContext.current as? Activity ?: return
    DisposableEffect(activity) {
        val w = activity.window
        val previous = w.attributes.screenBrightness
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        w.attributes = w.attributes.apply { screenBrightness = 1f }
        onDispose {
            w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            w.attributes = w.attributes.apply { screenBrightness = previous }
        }
    }
}

@Composable
fun rememberNow(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) { value = System.currentTimeMillis(); delay(500) }
    }
    return now
}

@Composable
fun ActiveScreen(vm: MainViewModel) {
    val host by vm.hostState.collectAsStateWithLifecycle()
    val live = host as? HostState.Live
    val session: SessionState? = live?.session ?: (host as? HostState.Restoring)?.session
    val restoring = host is HostState.Restoring
    val now = rememberNow()
    val snackbar = remember { SnackbarHostState() }

    KeepScreenBright()
    val nicknames by vm.nicknames.collectAsStateWithLifecycle()
    var renaming by remember { mutableStateOf<String?>(null) }
    renaming?.let { mac ->
        val guest = session?.guests?.firstOrNull { it.mac == mac }
        RenameDialog(
            current = nicknames[mac] ?: guest?.name ?: "",
            deviceName = guest?.name,
            onDismiss = { renaming = null },
            onSave = { vm.renameGuest(mac, it); renaming = null },
        )
    }

    LaunchedEffect(Unit) {
        vm.events.collect { e ->
            when (e) {
                is HostEvent.Spike -> {
                    val r = snackbar.showSnackbar(
                        "Heavy use: ${formatBytes(e.bytesInWindow)} in 10 seconds",
                        actionLabel = "End now", duration = SnackbarDuration.Long,
                    )
                    if (r == SnackbarResult.ActionPerformed) vm.endForEveryone()
                }
                is HostEvent.Message -> snackbar.showSnackbar(e.text)
                else -> Unit // joins/leaves/kicks are announced by sound (SoundDirector)
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (session == null) {
            RestoringOverlay()
            return@Box
        }
        val caps = live?.capabilities ?: emptySet()
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                HeroBackground(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 36.dp, bottomEnd = 36.dp))) {
                    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 22.dp)) {
                        Header(session, now)
                        live?.notice?.let { Notice(it) }
                        Spacer(Modifier.height(18.dp))
                        QrCard(session)
                    }
                }
            Column(Modifier.padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(22.dp))
                Rings(session, now)
                Spacer(Modifier.height(20.dp))
                GuestsSection(
                    session, now, canKick = Capability.BLOCK_CLIENT in caps, tracks = session.tracksClients,
                    nicknames = nicknames, onKick = vm::kick, onUnkick = vm::unkick, onRename = { mac -> renaming = mac },
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = vm::extend,
                        modifier = Modifier.weight(1f).height(56.dp),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Icon(Icons.Rounded.MoreTime, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                        Text("+2 min · 20 MB", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = vm::addGuestSlot,
                        enabled = session.guestLimit < Presets.MAX_GUESTS,
                        modifier = Modifier.weight(1f).height(56.dp),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Icon(Icons.Rounded.PersonAdd, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                        Text("One more", maxLines = 1)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "* Limits and per-person data are approximate.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
            }
            }
            Surface(color = MaterialTheme.colorScheme.background, shadowElevation = 8.dp) {
                Box(Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp)) {
                    HeroButton(
                        text = "END FOR EVERYONE",
                        icon = Icons.Rounded.PowerSettingsNew,
                        onClick = vm::endForEveryone,
                        container = AppTheme.extra.danger,
                        content = AppTheme.extra.onDanger,
                        loading = restoring,
                        loadingText = "Restoring your hotspot…",
                    )
                }
            }
        }
        StatusBarBackdrop(AppTheme.extra.heroStart)
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 110.dp))
        AnimatedVisibility(restoring, enter = fadeIn(), exit = fadeOut()) { RestoringOverlay() }
    }
}

@Composable
private fun Header(s: SessionState, now: Long) {
    val extra = AppTheme.extra
    val left = s.timeLeftMs(now)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val c = if (s.waitingForGuests) extra.warning else extra.glow
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(c.copy(alpha = 0.16f)).padding(start = 4.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LiveDot(c)
            Text(if (s.waitingForGuests) "WAITING" else "LIVE", style = MaterialTheme.typography.labelMedium, color = c)
        }
        Spacer(Modifier.weight(1f))
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.10f)).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Group, null, tint = extra.onHero, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("${s.connectedCount}/${s.guestLimit}", style = MaterialTheme.typography.labelLarge, color = extra.onHero)
        }
    }
    Spacer(Modifier.height(14.dp))
    val headline = when {
        s.waitingForGuests && s.tracksClients -> "Ask them to scan the code"
        s.waitingForGuests -> "Ready to share"
        !s.tracksClients -> "Sharing · ${left?.let { formatClock(it) } ?: "--"} left"
        else -> "Sharing with ${plural(s.connectedCount, "person", "people")} · ${left?.let { formatClock(it) } ?: "--"} left"
    }
    Text(headline, style = MaterialTheme.typography.headlineSmall, color = extra.onHero, modifier = Modifier.fillMaxWidth())
    if (s.waitingForGuests && s.tracksClients) {
        Text(
            "The timer starts when the first person connects.",
            style = MaterialTheme.typography.bodyMedium,
            color = extra.onHeroMuted,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun Notice(text: String) {
    Surface(
        shape = RoundedCornerShape(14.dp), color = AppTheme.extra.warning.copy(alpha = 0.14f),
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Info, null, tint = AppTheme.extra.warning)
            Spacer(Modifier.width(10.dp))
            Text(text, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun QrCard(s: SessionState) {
    val extra = AppTheme.extra
    Surface(
        shape = RoundedCornerShape(32.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth().scanBorder(),
    ) {
        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.clip(RoundedCornerShape(24.dp)).background(extra.qrBackground).padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                QrCode(WifiQr.payload(s.temp), 236.dp, foreground = extra.qrForeground, background = extra.qrBackground)
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.QrCodeScanner, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Text(
                    "Scan with the camera app",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(16.dp))
            CredentialField("Network", s.temp.ssid, MonoCredential.copy(fontSize = 22.sp))
            Spacer(Modifier.height(10.dp))
            s.temp.passphrase?.let { CredentialField("Password", it, MonoCredential) }
        }
    }
}

@Composable
private fun Rings(s: SessionState, now: Long) {
    val extra = AppTheme.extra
    val left = s.timeLeftMs(now)
    val total = s.totalMs().coerceAtLeast(1)
    val timeFrac = if (left == null) 1f else left.toFloat() / total
    val timeColor = when {
        timeFrac > 0.5f -> extra.success
        timeFrac > 0.2f -> extra.warning
        else -> extra.danger
    }
    val poolFrac = s.poolFraction()
    val poolColor = if (poolFrac < 0.75f) extra.data else extra.warning
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        RingStat("Time left", timeFrac, timeColor) {
            Text(left?.let { formatClock(it) } ?: formatClock(total), style = MaterialTheme.typography.headlineMedium)
            Text(if (left == null) "not started" else "of ${formatClock(total)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        RingStat("Data pool used", poolFrac, poolColor) {
            if (s.dataBytesAvailable) {
                Text(formatBytes(s.usedBytes), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                Text("of ${formatBytes(s.poolBytes)}*", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(formatBytes(s.poolBytes), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                Text("not measurable", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun RingStat(label: String, progress: Float, color: Color, content: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        ProgressRing(progress, color, size = 148.dp) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
        }
        Spacer(Modifier.height(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private val avatarColors = listOf(
    Color(0xFF0E7C66), Color(0xFF3A6EA5), Color(0xFF8E4FB3), Color(0xFFC2185B), Color(0xFFE07A00), Color(0xFF5D7A1F),
)

@Composable
private fun GuestsSection(
    s: SessionState,
    now: Long,
    canKick: Boolean,
    tracks: Boolean,
    nicknames: Map<String, String>,
    onKick: (String) -> Unit,
    onUnkick: (String) -> Unit,
    onRename: (String) -> Unit,
) {
    SectionLabel("Guests")
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth().animateContentSize()) {
        Column(Modifier.padding(vertical = 6.dp)) {
            when {
                !tracks -> EmptyGuests("This mode can't see who's connected. Use your phone's hotspot screen to check.")
                s.guests.isEmpty() -> EmptyGuests("No one yet. Up to ${plural(s.guestLimit, "person", "people")} can join.")
                else -> s.guests.forEachIndexed { i, g ->
                    androidx.compose.runtime.key(g.mac) {
                        Box(Modifier.enterRise()) { GuestRow(i, g, nicknames[g.mac], now, canKick, onKick, onUnkick, onRename) }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyGuests(text: String) {
    Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(14.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun GuestRow(
    index: Int,
    g: Guest,
    nickname: String?,
    now: Long,
    canKick: Boolean,
    onKick: (String) -> Unit,
    onUnkick: (String) -> Unit,
    onRename: (String) -> Unit,
) {
    val active = g.isLive
    val alpha = if (active) 1f else 0.5f
    // Your name for them > the name their phone reports > a numbered fallback.
    val name = nickname ?: g.name ?: "Guest ${index + 1}"
    val subtitle = when {
        nickname != null && g.name != null && !sameName(g.name, nickname) -> "Phone: ${g.name}"
        nickname == null && g.name == null -> "No device name. Tap ✎ to name them"
        else -> null
    }
    val leftMs = (g.expiresAtMs - now).coerceAtLeast(0)
    val totalMs = (g.expiresAtMs - g.firstSeenMs).coerceAtLeast(1)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(avatarColors[index % avatarColors.size].copy(alpha = 0.15f * alpha + 0.05f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                name.first().uppercase(),
                style = MaterialTheme.typography.titleMedium,
                color = avatarColors[index % avatarColors.size].copy(alpha = alpha),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                    modifier = Modifier.weight(1f, fill = false),
                )
                IconButton(onClick = { onRename(g.mac) }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Edit, "Rename $name", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val status = when (g.status) {
                GuestStatus.CONNECTED -> "${formatClock(now - g.firstSeenMs)} on · ~${formatBytes(g.estBytes)}${if (g.exactBytes) "" else "*"}"
                GuestStatus.AWAY -> "Disconnected · ~${formatBytes(g.estBytes)}*"
                GuestStatus.KICKED -> "Removed by you"
                GuestStatus.TIME_UP -> "Time's up"
            }
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(g.mac, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
            if (active) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { leftMs.toFloat() / totalMs },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = if (leftMs < 30_000) AppTheme.extra.danger else MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    drawStopIndicator = {},
                )
            }
        }
        if (active && canKick) {
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = { onKick(g.mac) }) {
                Icon(Icons.Rounded.PersonRemove, null, Modifier.size(18.dp), tint = AppTheme.extra.danger)
                Spacer(Modifier.width(6.dp))
                Text("Kick", color = AppTheme.extra.danger)
            }
        } else if (canKick && (g.status == GuestStatus.KICKED || g.status == GuestStatus.TIME_UP)) {
            // Undo: unblock them. They keep the time they had left (or get +2 min if it ran out).
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = { onUnkick(g.mac) }) {
                Icon(Icons.AutoMirrored.Rounded.Undo, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Text("Let back in", color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun RenameDialog(current: String, deviceName: String?, onDismiss: () -> Unit, onSave: (String?) -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Name this guest") },
        text = {
            Column {
                deviceName?.let {
                    Text("Their phone calls itself “$it”.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                }
                OutlinedTextField(
                    value = text, onValueChange = { text = it.take(30) },
                    placeholder = { Text("e.g. Man in blue shirt") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                )
                Spacer(Modifier.height(6.dp))
                Text("Remembered for this device next time too.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { onSave(null) }) { Text("Clear name") } },
    )
}

@Composable
fun RestoringOverlay() {
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = 0.94f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            CircularProgressIndicator(Modifier.size(56.dp), strokeWidth = 5.dp)
            Spacer(Modifier.height(24.dp))
            Text("Destroying the temporary network", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                "Putting your own hotspot back…",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            Icon(Icons.Rounded.Bolt, null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

/** "Redmi 8" and "redmi8" are the same name for display purposes. */
internal fun sameName(a: String, b: String): Boolean {
    fun norm(x: String) = x.lowercase().filter { it.isLetterOrDigit() }
    return norm(a) == norm(b)
}
