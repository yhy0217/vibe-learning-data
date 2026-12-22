package com.faire.core.jobqueue.amazonsqs

import com.faire.core.jobqueue.DlxJobManager
import jakarta.inject.Inject

internal class NoopSqsDlxJobManager @Inject constructor() : DlxJobManager {
    override val queueNames: List<String>
        get() = listOf()

    override fun scan(queue: String, jobPropertiesToMatch: Map<String, String?>): String {
        return ""
    }

    override fun reenqueue(queue: String, rawJobs: String, userName: String?): Int {
        return 0
    }

    override fun delete(queue: String, rawJobs: String, userName: String?): Int {
        return 0
    }

    override fun approximateDeadLetterCount(liveQueueName: String): Int {
        return 0
    }

    override fun approximateBacklog(liveQueueName: String): Int {
        return 0
    }
}
