package app.viewonce.wifi.ui

import app.viewonce.wifi.ui.components.SystemBarIcons
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.viewonce.wifi.session.HostState
import app.viewonce.wifi.ui.screens.ActiveScreen
import app.viewonce.wifi.ui.screens.ManualSetupScreen
import app.viewonce.wifi.ui.screens.OnboardingScreen
import app.viewonce.wifi.ui.screens.ReadyScreen
import app.viewonce.wifi.ui.screens.RestoreFailedScreen
import app.viewonce.wifi.ui.screens.RestoredScreen
import app.viewonce.wifi.ui.screens.SettingsScreen
import app.viewonce.wifi.ui.screens.SetupScreen

private enum class Route { SETUP, ONBOARDING, SETTINGS, READY, MANUAL_SETUP, ACTIVE, RESTORED, FAILED }

@Composable
fun AppRoot(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val host by vm.hostState.collectAsStateWithLifecycle()
    val showSettings by vm.showSettings.collectAsStateWithLifecycle()
    val showSetup by vm.showSetup.collectAsStateWithLifecycle()
    val motion = app.viewonce.wifi.ui.theme.AppTheme.motion

    val route = when {
        showSetup && host !is HostState.Live && host !is HostState.Restoring -> Route.SETUP
        !settings.onboardingDone -> Route.ONBOARDING
        host is HostState.Live && (host as HostState.Live).isManual && !(host as HostState.Live).manualConfirmed -> Route.MANUAL_SETUP
        host is HostState.Live || host is HostState.Restoring -> Route.ACTIVE
        host is HostState.Done -> Route.RESTORED
        host is HostState.RestoreFailed -> Route.FAILED
        showSettings -> Route.SETTINGS
        else -> Route.READY
    }

    BackHandler(enabled = route == Route.SETTINGS) { vm.closeSettings() }
    SystemBarIcons(overDarkHero = route == Route.READY || route == Route.ACTIVE)

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        AnimatedContent(
            targetState = route,
            transitionSpec = {
                if (motion) (fadeIn(tween(320)) + scaleIn(tween(320), initialScale = 0.96f)) togetherWith fadeOut(tween(180))
                else EnterTransition.None togetherWith ExitTransition.None
            },
            label = "route",
        ) { r ->
            when (r) {
                Route.SETUP -> SetupScreen(vm)
                Route.ONBOARDING -> OnboardingScreen(vm)
                Route.SETTINGS -> SettingsScreen(vm)
                Route.READY -> ReadyScreen(vm)
                Route.MANUAL_SETUP -> ManualSetupScreen(vm)
                Route.ACTIVE -> ActiveScreen(vm)
                Route.RESTORED -> RestoredScreen(vm)
                Route.FAILED -> RestoreFailedScreen(vm)
            }
        }
    }
}
