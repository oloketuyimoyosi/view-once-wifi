@file:OptIn(ExperimentalMaterial3Api::class)

package app.viewonce.wifi.ui.screens

import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import app.viewonce.wifi.graph
import kotlin.math.roundToInt
import app.viewonce.wifi.ui.formatMinutes
import app.viewonce.wifi.ui.components.StatusBarBackdrop
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material.icons.rounded.Insights
import app.viewonce.wifi.ui.components.HeroBackground
import app.viewonce.wifi.ui.components.SignalOrb
import app.viewonce.wifi.ui.components.BrandMark
import app.viewonce.wifi.ui.components.enterRise
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.InputChip
import androidx.compose.material3.Switch
import app.viewonce.wifi.hotspot.HotspotConfig
import androidx.compose.material3.FilterChip
import app.viewonce.wifi.session.PasswordStyle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.ui.unit.sp
import app.viewonce.wifi.ui.theme.MonoCredential
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.viewonce.wifi.hotspot.FakeBackend
import app.viewonce.wifi.session.HostState
import app.viewonce.wifi.session.MB
import app.viewonce.wifi.session.Preset
import app.viewonce.wifi.session.PresetKind
import app.viewonce.wifi.session.Presets
import app.viewonce.wifi.ui.MainViewModel
import app.viewonce.wifi.ui.formatBytes
import app.viewonce.wifi.ui.plural
import app.viewonce.wifi.ui.components.GuestStepper
import app.viewonce.wifi.ui.components.HeroButton
import app.viewonce.wifi.ui.components.IconBadge
import app.viewonce.wifi.ui.components.SectionLabel
import app.viewonce.wifi.ui.components.SelectableCard
import app.viewonce.wifi.ui.components.StatusPill
import app.viewonce.wifi.ui.theme.AppTheme

fun presetIcon(kind: PresetKind): ImageVector = when (kind) {
    PresetKind.QUICK -> Icons.Rounded.Payments
    PresetKind.DATA -> Icons.Rounded.SimCard
    PresetKind.MESSAGE -> Icons.AutoMirrored.Rounded.Chat
    PresetKind.CUSTOM -> Icons.Rounded.Tune
}

@Composable
fun ReadyScreen(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val host by vm.hostState.collectAsStateWithLifecycle()
    val original by vm.original.collectAsStateWithLifecycle()
    val shizuku by vm.shizukuStatus.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var presetId by rememberSaveable { mutableStateOf(settings.lastPresetId) }
    var guests by rememberSaveable { mutableIntStateOf(settings.lastGuests) }
    val preset = Presets.byId(presetId)
    val minutes = if (preset.kind == PresetKind.CUSTOM) settings.customMinutes else preset.minutes
    val mb = if (preset.kind == PresetKind.CUSTOM) settings.customMb else preset.mbPerGuest

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.share(presetId, guests)
    }
    fun onShare() {
        val needsNotif = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsNotif) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.share(presetId, guests)
    }

    val temp by vm.tempCreds.collectAsStateWithLifecycle()
    val saved by vm.savedNetworks.collectAsStateWithLifecycle()
    val tempValid = temp.ssid.isNotBlank() && temp.ssid.toByteArray().size <= 32 &&
        (temp.passphrase?.length ?: 0) in 8..63 && temp.ssid != original?.ssid
    val starting = host as? HostState.Starting
    val startError = (host as? HostState.StartFailed)?.error

    val canShare = (original != null || settings.backendPreference == FakeBackend.ID) && tempValid
    val scroll = rememberScrollState()
    val orbVisible by remember { derivedStateOf { scroll.value < 520 } }
    val full = vm.isFullControl(settings, shizuku)
    val extra = AppTheme.extra

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            // ---------- Hero: brand surface + broadcast orb ----------
            HeroBackground(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 36.dp, bottomEnd = 36.dp)),
            ) {
                Column(Modifier.fillMaxWidth().statusBarsPadding().padding(bottom = 18.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        BrandMark(size = 34.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("View-Once", style = MaterialTheme.typography.titleLarge, color = extra.onHero)
                        Text(" Wi-Fi", style = MaterialTheme.typography.titleLarge, color = extra.glow)
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = vm::openSettings) { Icon(Icons.Rounded.Settings, "Settings", tint = extra.onHero) }
                    }
                    Spacer(Modifier.height(10.dp))
                    // Your hotspot chip
                    Row(
                        Modifier.padding(horizontal = 20.dp).clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.10f))
                            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Lock, null, tint = extra.glow, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            original?.ssid?.let { "Your hotspot · $it" } ?: "Add your hotspot in Settings",
                            style = MaterialTheme.typography.labelLarge, color = extra.onHero, maxLines = 1,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier.clip(RoundedCornerShape(50))
                                .background(if (full) extra.glow.copy(alpha = 0.22f) else extra.warning.copy(alpha = 0.25f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                if (settings.backendPreference == FakeBackend.ID) "DEMO" else if (full) "FULL CONTROL" else "MANUAL",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (full) extra.glow else extra.warning,
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        SignalOrb(
                            label = if (starting != null) "STARTING" else "SHARE",
                            icon = Icons.Rounded.WifiTethering,
                            onClick = { onShare() },
                            enabled = canShare,
                            loading = starting != null,
                            sublabel = starting?.step ?: "${preset.title} · ${plural(guests, "person", "people")}",
                        )
                    }
                    AnimatedContent(
                        targetState = starting != null,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "heroFooter",
                        modifier = Modifier.fillMaxWidth(),
                    ) { isStarting ->
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            if (isStarting) {
                              Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                if (starting?.userAction == true) {
                                    // This phone won't let apps flip the hotspot switch: guide the user.
                                    Surface(
                                        shape = RoundedCornerShape(20.dp),
                                        color = Color.White.copy(alpha = 0.12f),
                                        modifier = Modifier.padding(horizontal = 20.dp).fillMaxWidth(),
                                    ) {
                                        Column(Modifier.padding(16.dp)) {
                                            Text(starting.step, style = MaterialTheme.typography.titleMedium, color = extra.onHero)
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                "Your phone doesn't let apps switch the hotspot. The guest name and password are already set, so just flip the hotspot switch in quick settings. We'll carry on by ourselves.",
                                                style = MaterialTheme.typography.bodySmall, color = extra.onHeroMuted,
                                            )
                                            Spacer(Modifier.height(10.dp))
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(
                                                    onClick = { app.viewonce.wifi.ui.SystemIntents.openHotspotSettings(context) },
                                                    colors = ButtonDefaults.buttonColors(containerColor = extra.glow, contentColor = Color.Black),
                                                    shape = RoundedCornerShape(14.dp),
                                                ) { Text("Open hotspot settings") }
                                                TextButton(onClick = vm::confirmUserToggle) { Text("It's on", color = extra.onHero) }
                                            }
                                        }
                                    }
                                }
                                TextButton(onClick = vm::cancelStart) {
                                    Icon(Icons.Rounded.Close, null, Modifier.size(18.dp), tint = extra.onHero)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Cancel", color = extra.onHero, style = MaterialTheme.typography.titleSmall)
                                }
                              }
                            } else {
                                Text(
                                    if (canShare) "One tap. A new network that vanishes when you're done."
                                    else if (!tempValid) "Fix the guest network name or password below."
                                    else "Add your hotspot name and password in Settings first.",
                                    style = MaterialTheme.typography.bodyMedium, color = extra.onHeroMuted,
                                    textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp, vertical = 12.dp),
                                )
                            }
                        }
                    }
                }
            }

            Column(Modifier.padding(horizontal = 20.dp)) {
                AnimatedVisibility(startError != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    Surface(
                        shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                    ) {
                        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.ErrorOutline, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                            Spacer(Modifier.width(12.dp))
                            Text(startError ?: "", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                            IconButton(onClick = vm::dismiss) { Icon(Icons.Rounded.Close, "Dismiss", tint = MaterialTheme.colorScheme.onErrorContainer) }
                        }
                    }
                }

                val wantsShizuku = settings.backendPreference != FakeBackend.ID &&
                    settings.backendPreference != app.viewonce.wifi.hotspot.ManualBackend.ID
                if (wantsShizuku && shizuku != app.viewonce.wifi.hotspot.shizuku.ShizukuStatus.READY) {
                    Spacer(Modifier.height(16.dp))
                    ShizukuStoppedBanner(onStart = { vm.openSetup(); vm.runSetup() })
                }

                Spacer(Modifier.height(22.dp))
                SectionLabel("What do they need?")
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Presets.all.chunked(2).forEachIndexed { r, row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEachIndexed { c, p ->
                                PresetCard(
                                    p, selected = p.id == presetId,
                                    customMinutes = settings.customMinutes, customMb = settings.customMb,
                                    modifier = Modifier.weight(1f).enterRise(80 * (r * 2 + c)),
                                ) {
                                    if (presetId != p.id) context.graph.sounds.play(app.viewonce.wifi.sound.Sfx.TAP)
                                    presetId = p.id
                                }
                            }
                        }
                    }
                }
                AnimatedVisibility(preset.kind == PresetKind.CUSTOM, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    CustomLimits(settings.customMinutes, settings.customMb, vm::setCustom)
                }

                Spacer(Modifier.height(22.dp))
                SectionLabel("How many people?")
                Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                    GuestStepper(guests, Presets.MIN_GUESTS..Presets.MAX_GUESTS, { guests = it }, Modifier.padding(16.dp))
                }

                Spacer(Modifier.height(16.dp))
                PlanSummary(minutes, mb, guests)

                Spacer(Modifier.height(22.dp))
                SectionLabel("Guests will see")
                TempNetworkCard(
                    ssid = temp.ssid,
                    pass = temp.passphrase ?: "",
                    onShuffle = vm::shuffleTemp,
                    onChange = vm::setTemp,
                    enabled = starting == null,
                    style = runCatching { PasswordStyle.valueOf(settings.passwordStyle) }.getOrDefault(PasswordStyle.EASY),
                    onStyle = vm::setPasswordStyle,
                    saved = saved,
                    onUseSaved = vm::useSaved,
                    onForgetSaved = { vm.forgetSaved(it) },
                    keep = settings.keepGuestNetwork,
                    onKeep = vm::setKeepGuestNetwork,
                )

                if (history.sessions > 0) {
                    Spacer(Modifier.height(16.dp))
                    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Insights, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                "This month you shared ${formatBytes(history.bytes)} with ${plural(history.people, "person", "people")}.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(110.dp))
            }
        }

        StatusBarBackdrop(extra.heroStart)

        // Compact Share bar, slides in once the orb has scrolled away.
        AnimatedVisibility(
            visible = !orbVisible,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Box(
                Modifier.background(
                    Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.background))
                ).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 14.dp),
            ) {
                HeroButton(
                    text = "SHARE",
                    icon = Icons.Rounded.WifiTethering,
                    onClick = { onShare() },
                    loading = starting != null,
                    loadingText = starting?.step,
                    enabled = canShare,
                )
            }
        }
    }
}

/** Colour for each need, so presets are recognisable at a glance. */
@Composable
fun presetColor(kind: PresetKind): Color = when (kind) {
    PresetKind.QUICK -> AppTheme.extra.success
    PresetKind.DATA -> AppTheme.extra.data
    PresetKind.MESSAGE -> androidx.compose.ui.graphics.Color(0xFFE0559A) // pink: never collides with any theme's data colour
    PresetKind.CUSTOM -> AppTheme.extra.warning
}

@Composable
private fun PresetCard(
    p: Preset,
    selected: Boolean,
    customMinutes: Int,
    customMb: Int,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val (min, mb) = if (p.kind == PresetKind.CUSTOM) customMinutes to customMb else p.minutes to p.mbPerGuest
    val color = presetColor(p.kind)
    val motion = AppTheme.motion
    val scale by animateFloatAsState(
        if (selected && motion) 1.03f else 1f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "presetScale",
    )
    SelectableCard(selected, onClick, modifier.height(150.dp).graphicsLayer { scaleX = scale; scaleY = scale }) {
        Box(
            Modifier.fillMaxSize()
                .background(
                    if (selected) Brush.verticalGradient(listOf(color.copy(alpha = 0.16f), Color.Transparent))
                    else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
                )
                .padding(16.dp),
        ) {
            Column {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(14.dp))
                        .background(Brush.linearGradient(listOf(color, color.copy(alpha = 0.65f)))),
                    contentAlignment = Alignment.Center,
                ) { Icon(presetIcon(p.kind), null, tint = Color.White, modifier = Modifier.size(24.dp)) }
                Spacer(Modifier.weight(1f))
                Text(p.title, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                Spacer(Modifier.height(2.dp))
                Text(
                    "${formatMinutes(min)} · ${formatBytes(mb * MB)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) color else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Bold,
                )
            }
            AnimatedVisibility(selected, modifier = Modifier.align(Alignment.TopEnd), enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                Box(
                    Modifier.size(24.dp).clip(CircleShape).background(color),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
            }
        }
    }
}

@Composable
private fun CustomLimits(minutes: Int, mb: Int, onChange: (Int, Int) -> Unit) {
    Surface(
        shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
    ) {
        Column(Modifier.padding(18.dp)) {
            val minSteps = Presets.MINUTE_STEPS
            val mbSteps = Presets.MB_STEPS
            Row { Text("Time per person", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Text(formatMinutes(minutes), style = MaterialTheme.typography.titleSmall) }
            Slider(
                value = Presets.nearestStep(minSteps, minutes).toFloat(),
                onValueChange = { onChange(minSteps[it.roundToInt().coerceIn(minSteps.indices)], mb) },
                valueRange = 0f..(minSteps.size - 1).toFloat(),
                steps = minSteps.size - 2,
            )
            Spacer(Modifier.height(6.dp))
            Row { Text("Data per person", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Text(formatBytes(mb * MB), style = MaterialTheme.typography.titleSmall) }
            Slider(
                value = Presets.nearestStep(mbSteps, mb).toFloat(),
                onValueChange = { onChange(minutes, mbSteps[it.roundToInt().coerceIn(mbSteps.indices)]) },
                valueRange = 0f..(mbSteps.size - 1).toFloat(),
                steps = mbSteps.size - 2,
            )
            Row(Modifier.fillMaxWidth()) {
                Text("5 MB", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Text("50 GB", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (mb >= 1024 && minutes < 30) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Big download? ${formatBytes(mb * MB)} usually needs more than ${formatMinutes(minutes)}. Raise the time too.",
                    style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.warning,
                )
            }
        }
    }
}

@Composable
private fun PlanSummary(minutes: Int, mb: Int, guests: Int) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            SummaryItem("Each person", formatMinutes(minutes))
            SummaryItem("Shared pool", formatBytes(mb * MB * guests))
            SummaryItem("Max people", "$guests")
        }
    }
}

@Composable
private fun SummaryItem(label: String, value: String) {
    Column {
        Text(value, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f))
    }
}

/** Preview of the temporary network. Shuffle for a fresh random pair, or edit to type your own. */
@Composable
private fun TempNetworkCard(
    ssid: String,
    pass: String,
    onShuffle: () -> Unit,
    onChange: (String, String) -> Unit,
    enabled: Boolean,
    style: PasswordStyle,
    onStyle: (PasswordStyle) -> Unit,
    saved: List<HotspotConfig>,
    onUseSaved: (HotspotConfig) -> Unit,
    onForgetSaved: (String) -> Unit,
    keep: Boolean,
    onKeep: (Boolean) -> Unit,
) {
    val reusing = saved.any { it.ssid == ssid && it.passphrase == pass }
    var editing by rememberSaveable { mutableStateOf(false) }
    val ssidError = ssid.isBlank() || ssid.toByteArray().size > 32
    val passError = pass.length !in 8..63
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            if (editing) {
                OutlinedTextField(
                    value = ssid, onValueChange = { onChange(it.take(32), pass) },
                    label = { Text("Temporary name") }, singleLine = true, isError = ssidError,
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = pass, onValueChange = { onChange(ssid, it.take(63)) },
                    label = { Text("Temporary password") }, singleLine = true, isError = passError,
                    supportingText = { Text(if (passError) "8–63 characters" else "Guests type this if they can't scan") },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                )
            } else {
                Text("Network", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(ssid, style = MonoCredential.copy(fontSize = 20.sp))
                Spacer(Modifier.height(8.dp))
                Text("Password", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(pass, style = MonoCredential.copy(fontSize = 20.sp))
            }
            Spacer(Modifier.height(12.dp))
            Text("Password style", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PasswordStyle.entries.forEach { s ->
                    FilterChip(
                        selected = s == style,
                        onClick = { onStyle(s); editing = false },
                        enabled = enabled,
                        label = { Text(s.label) },
                        leadingIcon = if (s == style) ({ Icon(Icons.Rounded.Check, null, Modifier.size(16.dp)) }) else null,
                    )
                }
            }
            Text(
                when (style) {
                    PasswordStyle.EASY -> "A word and 4 digits. Easy to read out to someone."
                    PasswordStyle.NUMBERS -> "8 digits. Easiest to type on any phone."
                    PasswordStyle.STRONG -> "12 random characters. Best when you only share by QR."
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton(onClick = { onShuffle(); editing = false }, enabled = enabled, shape = RoundedCornerShape(14.dp)) {
                    Icon(Icons.Rounded.Shuffle, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Generate new")
                }
                OutlinedButton(onClick = { editing = !editing }, enabled = enabled && !(editing && (ssidError || passError)), shape = RoundedCornerShape(14.dp)) {
                    Icon(if (editing) Icons.Rounded.Check else Icons.Rounded.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(if (editing) "Done" else "Edit")
                }
            }
            if (saved.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text("Use a previous network", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    saved.forEach { cfg ->
                        val selected = cfg.ssid == ssid && cfg.passphrase == pass
                        InputChip(
                            selected = selected,
                            onClick = { onUseSaved(cfg); editing = false },
                            enabled = enabled,
                            label = { Text(cfg.ssid, maxLines = 1) },
                            leadingIcon = { Icon(Icons.Rounded.History, null, Modifier.size(16.dp)) },
                            trailingIcon = {
                                Icon(
                                    Icons.Rounded.Close, "Forget ${cfg.ssid}",
                                    Modifier.size(16.dp).clickable(enabled = enabled) { onForgetSaved(cfg.ssid) },
                                )
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Keep using this network", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Use the same name and password next time, so it doesn't pile up in people's Wi-Fi lists",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = keep, onCheckedChange = onKeep, enabled = enabled)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (reusing || keep) {
                    "Heads-up: anyone who joined this network before can reconnect automatically while it's on (still within your limits). Tap “Generate new” for a fresh one."
                } else {
                    "A new name and password every time. Once the session ends, guests can't use it again."
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (reusing || keep) AppTheme.extra.warning else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
