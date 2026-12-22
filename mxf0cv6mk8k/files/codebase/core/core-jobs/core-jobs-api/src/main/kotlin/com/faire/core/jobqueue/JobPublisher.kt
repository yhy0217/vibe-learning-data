package com.faire.core.jobqueue

import org.joda.time.DateTime
import java.time.Duration

/**
 * This publishes the jobs.
 */
interface JobPublisher {
    fun <J : MqJob> publish(job: J)

    fun <J : MqJob> publishInBatch(jobs: List<J>)

    val maxDelay: Duration

    fun <J : MqJob> publish(job: J, delay: Duration)

    fun <J : MqJob> publishBatch(jobs: List<JobWithDelay<J>>)

    fun <J : MqJob> delayedPublish(job: J, publishAt: DateTime)

    fun <J : MqJob> delayedPublishInBatch(jobs: List<JobWithPublishAt<J>>)

    companion object {
        const val ROOT_OPERATION_ID_HEADER_NAME = "X-ROOT-OPERATION-ID"
        const val ROOT_OPERATION_TYPE_HEADER_NAME = "X-ROOT-OPERATION-TYPE"
        const val PARENT_OPERATION_ID_HEADER_NAME = "X-PARENT-OPERATION-ID"
        const val PARENT_OPERATION_TYPE_HEADER_NAME = "X-PARENT-OPERATION-TYPE"
    }
}

data class JobWithDelay<J : MqJob>(val job: J, val delay: Duration)

/**
 * Argument for delayedPublish and delayedPublishInBatch.
 */
data class JobWithPublishAt<J : MqJob>(val job: J, val publishAt: DateTime)
