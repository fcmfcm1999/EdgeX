package com.fan.edgex.service

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import com.fan.edgex.utils.UpdateCheckRunner
import com.fan.edgex.utils.UpdateChecker
import kotlin.concurrent.thread

/**
 * App-process JobScheduler fallback for periodic 48-hour update checks.
 * Ensures update checks still run even if the LSPosed hook is temporarily inactive.
 */
class UpdateCheckJobService : JobService() {

    override fun onStartJob(params: JobParameters): Boolean {
        val appContext = applicationContext
        thread(name = "EdgeXUpdateCheckJob") {
            try {
                UpdateCheckRunner.run(appContext, force = false)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = false

    companion object {
        private const val TAG = "UpdateCheckJobService"
        private const val JOB_ID = 7390

        fun syncSchedule(context: Context) {
            val appContext = context.applicationContext
            val scheduler = appContext.getSystemService(JobScheduler::class.java) ?: return
            if (!UpdateChecker.isAutoCheckEnabled(appContext)) {
                scheduler.cancel(JOB_ID)
                return
            }
            if (scheduler.getPendingJob(JOB_ID) != null) return

            val jobInfo = JobInfo.Builder(
                JOB_ID,
                ComponentName(appContext, UpdateCheckJobService::class.java),
            )
                .setPeriodic(UpdateChecker.CHECK_INTERVAL_MS)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build()

            val result = scheduler.schedule(jobInfo)
            if (result != JobScheduler.RESULT_SUCCESS) {
                Log.w(TAG, "Failed to schedule periodic update job: $result")
            }
        }
    }
}
