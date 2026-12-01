@file:OptIn(ExperimentalMaterial3Api::class)

package app.viewonce.wifi.ui.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.viewonce.wifi.storage.AppSettings
import app.viewonce.wifi.ui.components.BrandMark
import app.viewonce.wifi.ui.components.HeroBackground
import app.viewonce.wifi.ui.theme.Accent
import app.viewonce.wifi.ui.theme.Accents
import app.viewonce.wifi.ui.theme.AppTheme
import app.viewonce.wifi.ui.theme.ThemeMode

/** Settings → Appearance: mode, accent theme (with live preview), pure black, animations. */
@Composable
fun AppearanceSection(settings: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit) {
    val mode = runCatching { ThemeMode.valueOf(settings.themeMode) }.getOrDefault(ThemeMode.SYSTEM)
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            ThemePreview()
            Spacer(Modifier.height(16.dp))

            Text("Mode", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(8.dp))
            val modes = ThemeMode.entries
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                modes.forEachIndexed { i, m ->
                    SegmentedButton(
                        selected = m == mode,
                        onClick = { update { it.copy(themeMode = m.name) } },
                        shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                        icon = {
                            Icon(
                                when (m) {
                                    ThemeMode.SYSTEM -> Icons.Rounded.BrightnessAuto
                                    ThemeMode.LIGHT -> Icons.Rounded.LightMode
                                    ThemeMode.DARK -> Icons.Rounded.DarkMode
                                },
                                null, Modifier.size(18.dp),
                            )
                        },
                    ) { Text(m.label) }
                }
            }

            Spacer(Modifier.height(18.dp))
            Text("Theme", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Accents.all.forEach { a ->
                    AccentSwatch(a, selected = a.id == settings.accent) { update { s -> s.copy(accent = a.id) } }
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SwitchRow(
                "Pure black",
                if (AppTheme.isDark) "True-black backgrounds for AMOLED screens. Saves battery." else "Used in dark mode",
                settings.pureBlack,
            ) { v -> update { it.copy(pureBlack = v) } }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SwitchRow(
                "Sounds",
                "Chimes when guests join or leave, kicks, warnings and when your hotspot is back. Uses your media volume.",
                settings.sounds,
            ) { v -> update { it.copy(sounds = v) } }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SwitchRow(
                "Animations",
                "Pulses, springs and transitions. Off for a calmer, battery-friendlier app.",
                settings.animations,
            ) { v -> update { it.copy(animations = v) } }
        }
    }
}

/** A miniature of the Ready screen hero in the current theme. */
@Composable
private fun ThemePreview() {
    val extra = AppTheme.extra
    HeroBackground(Modifier.fillMaxWidth().height(132.dp).clip(RoundedCornerShape(20.dp))) {
        Row(Modifier.fillMaxSize().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BrandMark(size = 30.dp)
                Spacer(Modifier.height(10.dp))
                Text("View-Once", color = extra.onHero, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                Text("Live preview", color = extra.onHeroMuted, style = MaterialTheme.typography.bodySmall)
            }
            Box(
                Modifier.size(84.dp).clip(CircleShape).background(extra.orbBrush)
                    .border(2.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.WifiTethering, null, tint = Color.White, modifier = Modifier.size(22.dp))
                    Text("SHARE", color = Color.White, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp))
                }
            }
        }
    }
}

@Composable
private fun AccentSwatch(a: Accent, selected: Boolean, onClick: () -> Unit) {
    val motion = AppTheme.motion
    val scale by animateFloatAsState(
        if (selected && motion) 1.08f else 1f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "swatch",
    )
    Column(
        Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(52.dp).graphicsLayer { scaleX = scale; scaleY = scale }
                .border(
                    if (selected) 3.dp else 1.dp,
                    if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                    CircleShape,
                )
                .padding(4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(Brush.linearGradient(a.heroLight))
                drawCircle(Brush.linearGradient(listOf(a.orbStart, a.orbEnd)), radius = size.minDimension * 0.30f)
            }
            if (selected) Icon(Icons.Rounded.Check, "Selected", tint = Color.White, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(
            a.label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
