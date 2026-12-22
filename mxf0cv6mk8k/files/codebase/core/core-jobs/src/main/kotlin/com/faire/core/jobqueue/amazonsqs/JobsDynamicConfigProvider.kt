package com.faire.core.jobqueue.amazonsqs

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.JobSettings
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.JOBS)

@Singleton
internal class JobsDynamicConfigProvider @Inject internal constructor(
    private val settings: Settings,
) {
    fun isConsumerDisabled(queueName: String): Boolean {
        return settings.get(JobSettings.DISABLE_ALL_JOB_CONSUMERS)
            || settings.get(JobSettings.DISABLED_JOB_CONSUMERS).contains(queueName)
    }

    fun isJobDisabled(messageId: String): Boolean {
        return settings.get(JobSettings.DISABLED_JOB_IDS).contains(messageId)
    }

    fun isQueueHighPriority(queueName: String): Boolean {
        return settings.get(JobSettings.HIGH_PRIORITY_JOB_CONSUMERS).contains(queueName)
    }

    fun isJobUsingLeases(queueName: String): Boolean {
        return settings.get(JobSettings.LEASED_JOBS).contains(queueName)
    }

    fun leasedJobPoolScalePercent(): Int {
        val scalePercent = settings.get(JobSettings.LEASED_JOB_POOL_SCALE_PERCENT)
        return if (scalePercent in 1..100) {
            scalePercent
        } else {
            logger.error("Misconfigured job lease scaling! Must be between 1 and 100!")
            100
        }
    }

    /**
     * Force all jobs to use leases.
     */
    fun forceJobLeasing(): Boolean {
        return settings.get(JobSettings.FORCE_JOB_LEASING)
    }

    /**
     * Returns the timeout in seconds for job execution on the specified queue.
     * A value of 0 means timeout is disabled.
     * Note when overriding timeouts on a per queue basis that there may be other factors limiting the execution time of a job.
     * For example, pods may get killed during deploys.
     */
    fun getJobTimeoutSeconds(queueName: String): Long {
        return settings.get(JobSettings.JOB_EXECUTION_TIMEOUT_SECONDS_FOR_QUEUE_OVERRIDE)[queueName]
            ?: settings.get(JobSettings.JOB_EXECUTION_TIMEOUT_SECONDS)
    }
}
