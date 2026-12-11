package com.example.zoomart

import android.app.job.JobParameters
import android.app.job.JobService
import com.example.zoomart.model.ArchiveJobManager

/** Background JobService that resumes queued/interrupted `.zoomart` archive jobs after restart. */
class ArchiveJobService : JobService() {

    override fun onStartJob(params: JobParameters?): Boolean {
        val p = params ?: return false
        ArchiveJobManager.resumePendingJobs(applicationContext)
        ArchiveJobManager.onQueueDrained {
            jobFinished(p, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean = true
}
