package com.faire.core.jobqueue

import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.logging.proto.ProductArea
import com.google.inject.Key

/**
 * Interface for defining a handler of [J] job type.
 *
 * @see com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueInstallerModule to install job handlers.
 */
interface JobHandler<in J : MqJob> {

    fun handle(job: J): JobRun

    /**
     * Called when the job is going to be dead-lettered. NOTE: there is an extremely small chance that this might not be
     * called if the server dies during processing and AWS moves the job to dead-letter for us.
     *
     * @param defaultMetricTags Tags used to provide context to the dead-letter metric. By default, this will be
     *    populated with the job handler's product area, pod, and pillar.
     * @return Tags/information used to tag dead-letter metrics.
     */
    fun onDeadLettered(job: J, jobRun: JobRun, defaultMetricTags: DeadLetterMetricTags): DeadLetterMetricTags {
        return defaultMetricTags
    }

    /**
     * Responsible for defining the seed map for the Scope the handler will run in.
     *
     * By default this will use the seed map the job has defined, but the handler can augment or override it entirely
     * when appropriate. Useful for cases where populating the seed map at enqueue time is expensive, and we want to push
     * it to the job execution instead.
     */
    fun generateSeedMap(job: J): Map<Key<*>, Any> {
        return job.seedMap()
    }

    /**
     * Can be thrown within a JobHandler to indicate that the job should not be retried due to an error.
     * The framework converts this into a [JobRun] object as JobRun.abort(message, cause).
     * Recommend only to throw this from JobHandler implementations, not from general service code.
     */
    class AbortJobException(message: String?, cause: Throwable? = null) : Exception(message, cause)

    /**
     * Can be thrown within a JobHandler to indicate that the job should not be retried.
     * The framework converts this into a [JobRun] object as JobRun.skip(message).
     * Recommend only to throw this from JobHandler implementations, not from general service code.
     */
    class SkipJobException(message: String?) : Exception(message)

    /**
     * Provides overriding capability for the product area for the dead letter metrics. This allows aggregate queues to
     * provide extra data and route metrics to the owning teams.
     *
     * @property productArea The product area to override the default with.
     * @property jobPriority The job priority to specified priority with. Some jobs may be higher criticality depending
     *   on the content of the job.
     * @property entityClass An optional class used to further cut metrics.
     * @property identifier An optional identifier used to further cut metrics.
     */
    data class DeadLetterMetricTags(
        val productArea: ProductArea,
        val jobPriority: JobPriority,
        val identifier: String? = null,
    )

    companion object {
        /**
         * MDC key carrying the current SQS attempt number for the job being processed.
         * Set by [com.faire.core.jobqueue.amazonsqs.AmazonSqsConsumer] before invoking the handler.
         */
        const val TAG_MESSAGE_ATTEMPT = "job_message.attempt"
    }
}
