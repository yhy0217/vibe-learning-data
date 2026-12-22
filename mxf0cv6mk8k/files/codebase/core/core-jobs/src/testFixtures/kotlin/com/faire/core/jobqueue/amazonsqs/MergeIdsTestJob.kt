package com.faire.core.jobqueue.amazonsqs

import com.faire.core.inject.typeLiteral
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.jobqueue.JobsPendingPublishPreprocessor
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.amazonsqs.MergeIdsTestJob.Action.NONE
import com.faire.core.jobqueue.amazonsqs.MergeIdsTestJob.Action.PUBLISH_JOB_RECURSIVE
import com.faire.core.jobqueue.amazonsqs.MergeIdsTestJob.Action.PUBLISH_JOB_RECURSIVE_IN_TRANSACTION
import com.faire.core.jobqueue.amazonsqs.MergeIdsTestJob.Action.THROW_IN_TRANSACTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

internal class MergeIdsTestJob(
    val ids: List<Int>,
    val performAction: Action = NONE,
) : MqJob {
    enum class Action {
        NONE,
        PUBLISH_JOB_RECURSIVE,
        PUBLISH_JOB_RECURSIVE_IN_TRANSACTION,
        THROW_IN_TRANSACTION,
    }

    companion object {
        val MERGE_IDS_TEST_JOB_CONFIG = AmazonSqsQueueConfig(
            queueName = "merge-ids-test",
            jobClass = MergeIdsTestJob::class.java,
            handlerClass = MergeIdsTestJobHandler::class.java,
            messageDelayMillis = 1L,
            jobsPendingPublishPreprocessorBindings = listOf { to(typeLiteral<MergeIdsTestJobPreprocessor>()) },
        )
    }
}

@Singleton
@TagProductArea(ProductArea.JOBS)
internal class MergeIdsTestJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
) : JobHandler<MergeIdsTestJob> {
    override fun handle(job: MergeIdsTestJob): JobRun {
        when (job.performAction) {
            NONE -> Unit
            PUBLISH_JOB_RECURSIVE -> {
                if (job.ids.isNotEmpty()) {
                    jobPublisher.publish(MergeIdsTestJob(job.ids.dropLast(1), job.performAction))
                }
            }
            PUBLISH_JOB_RECURSIVE_IN_TRANSACTION -> {
                if (job.ids.isNotEmpty()) {
                    transactor.callReplicaReadOnly {
                        jobPublisher.publish(MergeIdsTestJob(job.ids.dropLast(1), job.performAction))
                    }
                }
            }
            THROW_IN_TRANSACTION -> transactor.callReplicaReadOnly {
                throw IllegalStateException("throw!")
            }
        }

        return JobRun.done()
    }
}

internal class MergeIdsTestJobPreprocessor @Inject constructor() : JobsPendingPublishPreprocessor<MergeIdsTestJob> {
    override fun prepublish(jobs: List<JobWithDelay<MergeIdsTestJob>>): List<JobWithDelay<MergeIdsTestJob>> {
        return jobs.groupBy { it.job.performAction }
            .flatMap { (performAction, jobs) ->
                listOf(
                    JobWithDelay(
                        MergeIdsTestJob(
                            ids = jobs.flatMap { it.job.ids },
                            performAction = performAction,
                        ),
                        delay = Duration.ZERO,
                    ),
                )
            }
    }
}
