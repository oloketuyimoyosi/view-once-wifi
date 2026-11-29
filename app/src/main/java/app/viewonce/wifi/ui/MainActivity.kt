package app.viewonce.wifi.ui

import app.viewonce.wifi.ui.theme.Accents
import app.viewonce.wifi.ui.theme.ThemeMode
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.viewonce.wifi.service.EXTRA_QUICK_SHARE
import app.viewonce.wifi.ui.theme.ViewOnceTheme

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private var pendingQuickShare = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by vm.settings.collectAsStateWithLifecycle()
            val systemAnimations = remember {
                android.provider.Settings.Global.getFloat(contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
            }
            ViewOnceTheme(
                mode = runCatching { ThemeMode.valueOf(settings.themeMode) }.getOrDefault(ThemeMode.SYSTEM),
                accent = Accents.byId(settings.accent),
                pureBlack = settings.pureBlack,
                animations = settings.animations && systemAnimations,
            ) {
                AppRoot(vm)
            }
        }
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        vm.refreshShizuku()
        // Start the foreground service only once we're visible (background FGS-start rules).
        if (pendingQuickShare) {
            pendingQuickShare = false
            vm.quickShare()
        }
    }

    private fun handle(intent: Intent?) {
        if (intent?.getBooleanExtra(app.viewonce.wifi.service.Notifications.EXTRA_OPEN_SETUP, false) == true) {
            intent.removeExtra(app.viewonce.wifi.service.Notifications.EXTRA_OPEN_SETUP)
            vm.openSetup()
        }
        if (intent?.getBooleanExtra(EXTRA_QUICK_SHARE, false) == true) {
            intent.removeExtra(EXTRA_QUICK_SHARE)
            pendingQuickShare = true
        }
    }
}
