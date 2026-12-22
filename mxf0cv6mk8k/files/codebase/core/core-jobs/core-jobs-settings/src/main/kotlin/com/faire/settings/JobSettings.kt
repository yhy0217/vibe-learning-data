package com.faire.settings

import com.faire.core.logging.proto.ProductArea.JOBS
import com.faire.settings.definitions.ServiceSetting
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition
import org.joda.time.Duration

object JobSettings : ObjectSettingsCollectionDefinition(JOBS) {
    /**
     * Override the size of a lease pool for a specific queue.
     */
    val CONSUMER_COUNT_FOR_QUEUE_OVERRIDE: ServiceSetting<Map<String, Int>> by serviceConfiguration(
        docs = "Override the size of a lease pool for a specific queue.",
        defaultValue = mapOf(),
    )

    val FORCE_JOB_LEASING: ServiceSetting<Boolean> by serviceConfiguration(
        docs = """
        Forces all jobs to use leases, which they can do even if it's false.
        """.trimIndent(),
        defaultValue = false,
    )

    val DISABLED_JOB_CONSUMERS: ServiceSetting<List<String>> by serviceConfiguration(
        docs = "Job consumers to disable.",
        defaultValue = listOf(),
    )

    val DISABLED_JOB_IDS: ServiceSetting<List<String>> by serviceConfiguration(
        docs = "Jobs to disable.",
        defaultValue = listOf(),
    )

    val DISABLE_ALL_JOB_CONSUMERS: ServiceSetting<Boolean> by serviceConfiguration(
        docs = "Whether to disable all job consumers.",
        defaultValue = false,
    )

    val HIGH_PRIORITY_JOB_CONSUMERS: ServiceSetting<Set<String>> by serviceConfiguration(
        docs = "Set of job consumers that should be considered high priority.",
        defaultValue = setOf(),
    )

    val CHECK_JOB_REPLICA_TICKETS: ServiceSetting<Boolean> by serviceConfiguration(
        docs = "Whether to check job replica tickets.",
        defaultValue = false,
    )

    val LEASED_JOBS: ServiceSetting<Set<String>> by serviceConfiguration(
        docs = "Switches using leasing on/off for specific job queues",
        defaultValue = setOf(),
    )

    val LEASED_JOB_POOL_SCALE_PERCENT: ServiceSetting<Int> by serviceConfiguration(
        docs = """
        Multiplies default job consumer counts to scale them down. Unsafe to use for scaling up.
        
        This is multiplied by the defaultConsumerCount to get a total size for the lease pool.
        """.trimIndent(),
        defaultValue = 100,
    )

    val MAX_DELAY_TO_SEND_TO_DELAYER_SECONDS: ServiceSetting<Long> by serviceConfiguration(
        docs = """
        Maximum delay allowed for a delayed job.
        
        This defends against bugs that would schedule jobs years into the future. Default is 1 year.
        """.trimIndent(),
        defaultValue = Duration.standardDays(365).standardSeconds,
    )

    val TICKETED_JOBS_DELETION_ATTEMPTS: ServiceSetting<Int> by serviceConfiguration(
        docs = """
        The number of final attempts reserved out of `maxAttempts` for deleting a ticketed job if it never gets ready.

        It is recommended to set this >1 as any single deletion attempt may fail due to network, etc., but also <<10
        (the default maxAttempts) so the job itself can get enough attempts.
        """.trimIndent(),
        defaultValue = 1,
    )

    val JOB_EXECUTION_TIMEOUT_SECONDS: ServiceSetting<Long> by serviceConfiguration(
        docs = """
        Default maximum time in seconds a job handler is allowed to execute before being timed out.
        When a job times out:
        - The lease extension is stopped, causing the message to become visible after the visibility timeout
        - The executing thread is interrupted (for worker pool jobs)
        - The job is marked for retry

        A value of 0 disables the timeout (infinite execution time).
        """.trimIndent(),
        defaultValue = 0,
    )

    val JOB_EXECUTION_TIMEOUT_SECONDS_FOR_QUEUE_OVERRIDE: ServiceSetting<Map<String, Long>> by serviceConfiguration(
        docs = "Override the job timeout in seconds for a specific queue.",
        defaultValue = mapOf(),
    )

    val SQS_PUBLISH_MAX_PARALLEL_BATCHES: ServiceSetting<Int> by serviceConfiguration(
        docs = """
        Maximum number of SQS sendMessageBatch calls one publish keeps in flight at once.

        1 sends batches one at a time and stops at the first failed batch, so a publish takes the sum of its calls.
        Higher values send batches concurrently and attempt every batch before reporting failures, so a publish takes
        about as long as its slowest wave of calls. Each in-flight call holds one connection from the SqsClient pool,
        which job consumers share.
        """.trimIndent(),
        defaultValue = 1,
    )
}
