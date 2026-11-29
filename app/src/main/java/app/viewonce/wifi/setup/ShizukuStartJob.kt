package app.viewonce.wifi.setup

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import app.viewonce.wifi.graph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Runs after a reboot once Wi-Fi is available: switches Wireless debugging on (we hold
 * WRITE_SECURE_SETTINGS from setup), reconnects with our already-paired key and starts Shizuku.
 * Then finishes any unfinished session restore before the user turns the hotspot on.
 */
class ShizukuStartJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            val setup = applicationContext.graph.shizukuSetup
            val ok = setup.quietRestart()
            Log.i("ViewOnce/Setup", "auto-restart on Wi-Fi: $ok")
            if (ok) applicationContext.graph.controller.recover(restartHotspot = false)
            // Retry (with backoff, still only on Wi-Fi) unless it can never work without the user.
            jobFinished(params, !ok && setup.canAutoRestart)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        private const val JOB_ID = 7101
        fun cancel(context: Context) {
            context.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID)
        }

        fun schedule(context: Context) {
            val info = JobInfo.Builder(JOB_ID, ComponentName(context, ShizukuStartJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                .setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_LINEAR)
                .build()
            context.getSystemService(JobScheduler::class.java)?.schedule(info)
        }
    }
}
