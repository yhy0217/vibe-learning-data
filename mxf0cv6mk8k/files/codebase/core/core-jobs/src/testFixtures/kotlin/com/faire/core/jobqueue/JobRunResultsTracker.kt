package com.faire.core.jobqueue

import com.faire.common.concurrentMapOf
import com.faire.common.test.ResettableFake
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.ListAssert

/**
 * Use this if you want to query results for handled jobs in your test.
 */
@Singleton
class JobRunResultsTracker @Inject internal constructor() : ResettableFake {
    private val jobRunResultsByJob = concurrentMapOf<Class<*>, MutableList<JobRun>>()

    inline fun <reified J : MqJob> trackResultsFor() {
        trackResultsFor(J::class.java)
    }

    fun trackResultsFor(vararg jobClasses: Class<out MqJob>) {
        for (jobClass in jobClasses) {
            jobRunResultsByJob.put(jobClass, mutableListOf())
        }
    }

    inline fun <reified J : MqJob> getJobRunResults(): List<JobRun> {
        return getJobRunResults(J::class.java)
    }

    fun <J : MqJob> getJobRunResults(jobClass: Class<J>): List<JobRun> {
        return requireNotNull(jobRunResultsByJob[jobClass]) {
            "Not tracking results for ${jobClass.simpleName} " +
                "- call jobRunResultsTracker.trackResultsFor<${jobClass.simpleName}>() at start of test"
        }
    }

    inline fun <reified J : MqJob> assertJobRunResults(): ListAssert<JobRun> = assertThat(getJobRunResults<J>())

    internal fun <J : MqJob> maybeTrackResult(job: J, run: JobRun) {
        jobRunResultsByJob[job::class.java]?.add(run)
    }

    fun clearJobRuns() {
        // We only track if and only if the key is in the map, this clear doesn't remove tracking.
        for (key in jobRunResultsByJob.keys) {
            jobRunResultsByJob[key]?.clear()
        }
    }

    override fun reset() {
        jobRunResultsByJob.clear()
    }
}
