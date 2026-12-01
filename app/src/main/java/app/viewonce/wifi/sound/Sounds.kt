package app.viewonce.wifi.sound

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.util.Log
import app.viewonce.wifi.R
import app.viewonce.wifi.session.HostEvent
import app.viewonce.wifi.session.HostState
import app.viewonce.wifi.session.SessionController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** The app's sound set (synthesised by tools/make_sounds.py; see that file for the design). */
enum class Sfx(val res: Int) {
    START(R.raw.sfx_start),     // sharing started
    JOIN(R.raw.sfx_join),       // a guest joined
    LEAVE(R.raw.sfx_leave),     // a guest left
    KICK(R.raw.sfx_kick),       // you kicked someone
    UNKICK(R.raw.sfx_unkick),   // you let someone back in
    TICK(R.raw.sfx_tick),       // +2 min / one more guest
    WARN(R.raw.sfx_warn),       // 30 s left, pool at 80 %, data spike
    DONE(R.raw.sfx_done),       // hotspot restored
    ERROR(R.raw.sfx_error),     // restore failed
    TAP(R.raw.sfx_tap),         // copy, select
}

/**
 * Low-latency UI sounds on the media volume. Plays whenever the Sounds setting is on (also in
 * silent/vibrate mode); turn the media volume down or the switch off to mute.
 */
class SoundPlayer(context: Context, private val enabled: () -> Boolean) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val pool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(
            AudioAttributes.Builder()
                // Media volume (like games): plays even when the ringer is on silent/vibrate,
                // which is how most people keep their phone. The Sounds switch turns it off.
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()
    private val loaded = ConcurrentHashMap.newKeySet<Int>()
    private val ids: Map<Sfx, Int>

    init {
        pool.setOnLoadCompleteListener { _, id, status -> if (status == 0) loaded += id }
        ids = Sfx.entries.associateWith { pool.load(context, it.res, 1) }
    }

    fun play(sfx: Sfx, volume: Float = 0.9f) {
        if (!enabled()) return
        val id = ids[sfx] ?: return
        if (id !in loaded) { app.viewonce.wifi.DiagLog.log("Sound", "$sfx not loaded yet"); return }
        if (audio != null && audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
            app.viewonce.wifi.DiagLog.log("Sound", "media volume is 0, so $sfx is silent")
        }
        runCatching { pool.play(id, volume, volume, 1, 0, 1f) }
            .onFailure { Log.w("ViewOnce/Sound", "play failed", it) }
    }
}

/**
 * Turns session activity into sounds. Runs in the app scope, so it also works while the app is
 * in the background during a session (e.g. a guest joins while the phone is in your pocket).
 */
class SoundDirector(
    private val scope: CoroutineScope,
    private val controller: SessionController,
    private val sounds: SoundPlayer,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun start() {
        scope.launch {
            controller.events.collect { e ->
                when (e) {
                    is HostEvent.GuestJoined -> sounds.play(Sfx.JOIN)
                    is HostEvent.GuestLeft -> sounds.play(Sfx.LEAVE, 0.7f)
                    is HostEvent.Kicked -> sounds.play(Sfx.KICK)
                    is HostEvent.Unkicked -> sounds.play(Sfx.UNKICK)
                    HostEvent.Extended -> sounds.play(Sfx.TICK)
                    is HostEvent.Spike -> sounds.play(Sfx.WARN)
                    is HostEvent.Message -> Unit
                }
            }
        }
        scope.launch {
            var prev: HostState = HostState.Idle
            var warnedTime = false
            var warnedPool = false
            controller.state.collect { s ->
                when {
                    s is HostState.Live && prev !is HostState.Live -> {
                        sounds.play(Sfx.START); warnedTime = false; warnedPool = false
                    }
                    s is HostState.Done && prev !is HostState.Done -> sounds.play(Sfx.DONE)
                    s is HostState.RestoreFailed && prev !is HostState.RestoreFailed -> sounds.play(Sfx.ERROR)
                }
                if (s is HostState.Live) {
                    val left = s.session.timeLeftMs(clock())
                    if (!warnedTime && left != null && left in 1..30_000) { sounds.play(Sfx.WARN); warnedTime = true }
                    if (!warnedPool && s.session.dataBytesAvailable && s.session.poolFraction() >= 0.8f) {
                        sounds.play(Sfx.WARN); warnedPool = true
                    }
                }
                prev = s
            }
        }
    }
}
