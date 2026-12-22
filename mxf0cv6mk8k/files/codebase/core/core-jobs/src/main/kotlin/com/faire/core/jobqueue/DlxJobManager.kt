package com.faire.core.jobqueue

/**
 * Reads and replays the dead-letter queues of the SQS job queues, and reads approximate queue depths. [queueNames] lists
 * the dead-letter queue names that [scan], [reenqueue] and [delete] take. [approximateDeadLetterCount] (visible, in-flight
 * and delayed dead letters) and [approximateBacklog] (visible messages only) take the live queue's name.
 */
interface DlxJobManager {
    val queueNames: List<String>

    fun scan(queue: String, jobPropertiesToMatch: Map<String, String?>): String

    fun reenqueue(queue: String, rawJobs: String, userName: String?): Int

    fun delete(queue: String, rawJobs: String, userName: String?): Int

    fun approximateDeadLetterCount(liveQueueName: String): Int

    fun approximateBacklog(liveQueueName: String): Int
}
