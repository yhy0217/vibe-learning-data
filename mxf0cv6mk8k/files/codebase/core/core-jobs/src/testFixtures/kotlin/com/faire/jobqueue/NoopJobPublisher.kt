package com.faire.jobqueue

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.jobqueue.JobWithPublishAt
import com.faire.core.jobqueue.MqJob
import org.joda.time.DateTime
import java.time.Duration

/**
 * This is a fake job publisher that does NOT run any jobs.
 * This is simply used by tests to ensure that your job tried to be published.
 */
class NoopJobPublisher(override val maxDelay: Duration = Duration.ZERO) : JobPublisher {
    private val jobsPublishedStorage = mutableListOf<MqJob>()

    val jobsPublished: List<MqJob>
        get() = jobsPublishedStorage

    private val delayedJobs = mutableListOf<JobWithPublishAt<*>>()
    val jobsPublishedWithDelay = mutableListOf<Pair<MqJob, Duration>>()

    override fun <J : MqJob> publish(job: J) {
        jobsPublishedStorage.add(job)
    }

    override fun <J : MqJob> publish(job: J, delay: Duration) {
        jobsPublishedStorage.add(job)
        jobsPublishedWithDelay.add(job to delay)
    }

    override fun <J : MqJob> publishInBatch(jobs: List<J>) {
        jobsPublishedStorage.addAll(jobs)
    }

    override fun <J : MqJob> publishBatch(jobs: List<JobWithDelay<J>>) {
        jobsPublishedStorage.addAll(jobs.map { it.job })
        jobsPublishedWithDelay.addAll(jobs.map { it.job to it.delay })
    }

    override fun <J : MqJob> delayedPublish(job: J, publishAt: DateTime) {
        jobsPublishedStorage.add(job)
        delayedJobs.add(JobWithPublishAt(job, publishAt))
    }

    override fun <J : MqJob> delayedPublishInBatch(jobs: List<JobWithPublishAt<J>>) {
        jobsPublishedStorage.addAll(jobs.map { it.job })
        delayedJobs.addAll(jobs)
    }

    inline fun <reified J : MqJob> lastPublishedJob(): J? {
        return lastPublishedJob(J::class.java)
    }

    @Suppress("UNCHECKED_CAST")
    fun <J : MqJob> lastPublishedJob(jobClass: Class<J>): J? {
        return jobsPublishedStorage.lastOrNull { it.javaClass == jobClass } as J?
    }

    inline fun <reified J : MqJob> takePublishedJobs(): List<J> {
        return takePublishedJobs(J::class.java)
    }

    @Suppress("UNCHECKED_CAST")
    fun <J : MqJob> takePublishedJobs(jobClass: Class<J>): List<J> {
        return jobsPublishedStorage.filter { it.javaClass == jobClass } as List<J>
    }

    /**
     * Returns all delayed jobs of the specified type along with their publish times.
     * This is useful for verifying that jobs were scheduled with the correct delay.
     */
    inline fun <reified J : MqJob> getDelayedJobsByType(): List<JobWithPublishAt<J>> {
        return getDelayedJobsByType(J::class.java)
    }

    @Suppress("UNCHECKED_CAST")
    fun <J : MqJob> getDelayedJobsByType(jobClass: Class<J>): List<JobWithPublishAt<J>> {
        return delayedJobs.filter { jobClass.isInstance(it.job) } as List<JobWithPublishAt<J>>
    }

    inline fun <reified J : MqJob> takePublishedJobsWithDelay(): List<Pair<J, Duration>> {
        return takePublishedJobsWithDelay(J::class.java)
    }

    fun <J : MqJob> takePublishedJobsWithDelay(jobClass: Class<J>): List<Pair<J, Duration>> {
        return jobsPublishedWithDelay
            .filter { jobClass.isInstance(it.first) }
            .map { jobClass.cast(it.first) to it.second }
    }

    fun clear() {
        jobsPublishedStorage.clear()
        delayedJobs.clear()
        jobsPublishedWithDelay.clear()
    }
}
