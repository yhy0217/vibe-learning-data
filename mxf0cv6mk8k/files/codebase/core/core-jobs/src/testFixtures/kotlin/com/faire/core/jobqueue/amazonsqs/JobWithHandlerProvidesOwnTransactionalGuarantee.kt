package com.faire.core.jobqueue.amazonsqs

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Job that provides its own transactional guarantee so don't need a job ticket
 */
class JobWithHandlerProvidesOwnTransactionalGuarantee : MqJob {
    val status: JobRun = JobRun.done()

    companion object {
        val JOB_NOT_USE_JOB_TICKET_FOR_TRANSACTIONAL_GUARANTEE_CONFIG = AmazonSqsQueueConfig(
            queueName = "test",
            jobClass = JobWithHandlerProvidesOwnTransactionalGuarantee::class.java,
            handlerClass = TestHandlerProvidesOwnTransactionGuarantee::class.java,
            messageDelayMillis = 1L,
            jobHandlerProvidesOwnTransactionalGuarantee = true,
        )
    }
}
/**
 * Handles job that provides its own transactional guarantee so don't need a job ticket
 */
@TagProductArea(ProductArea.JOBS)
@Singleton
class TestHandlerProvidesOwnTransactionGuarantee @Inject internal constructor() :
    JobHandler<JobWithHandlerProvidesOwnTransactionalGuarantee> {
    private var handles = 0
    override fun handle(job: JobWithHandlerProvidesOwnTransactionalGuarantee): JobRun {
        handles++
        return job.status
    }
}
