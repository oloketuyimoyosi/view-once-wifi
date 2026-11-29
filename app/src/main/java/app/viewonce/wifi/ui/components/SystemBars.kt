package app.viewonce.wifi.ui.components

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import app.viewonce.wifi.ui.theme.AppTheme

/**
 * Status/navigation bar icon colours. Light icons over the dark brand hero, otherwise they follow
 * the app's own light/dark choice (which can differ from the phone's setting).
 */
@Composable
fun SystemBarIcons(overDarkHero: Boolean) {
    val activity = LocalContext.current as? Activity ?: return
    val dark = AppTheme.isDark
    DisposableEffect(overDarkHero, dark) {
        val c = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        c.isAppearanceLightStatusBars = !(overDarkHero || dark)
        c.isAppearanceLightNavigationBars = !dark
        onDispose { }
    }
}

/** Solid strip behind the status bar so scrolled content never runs under the clock. */
@Composable
fun StatusBarBackdrop(color: Color, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(color))
}
