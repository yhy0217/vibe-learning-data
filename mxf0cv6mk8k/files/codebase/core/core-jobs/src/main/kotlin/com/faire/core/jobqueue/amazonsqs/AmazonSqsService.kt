package com.faire.core.jobqueue.amazonsqs

import com.faire.common.Randoms
import com.faire.core.env.ContainerType
import com.faire.core.env.Env
import com.faire.core.env.ServiceName
import com.faire.core.jobqueue.JobQueueService
import com.faire.core.lifecycle.FaireLifecycleScheduledService
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.JOBS)

private val SQS_CONSUMER_ADJUST_INTERVAL_SECONDS = Duration.ofSeconds(30)

/**
 * Service that manages Amazon SQS.
 *
 * * It always tries to create queues at startup if they don't exist, so publishing always succeeds.
 * * It does *NOT* tag the queues due to API quotas. See [AmazonSqsTaggerTask] for that.
 * * If the container runs jobs, it manages SQS consumers, too.
 */
@Singleton
internal class AmazonSqsService @Inject constructor(
    private val amazonSqsInitializer: AmazonSqsInitializer,
    private val env: Env,
    private val serviceName: ServiceName,
    private val containerType: ContainerType,
    private val randoms: Randoms,
) : FaireLifecycleScheduledService(), JobQueueService {
    @Trace
    override fun startService() {
        amazonSqsInitializer.createQueues(env.name, serviceName.serviceName)
        if (containerType.runJobs) {
            amazonSqsInitializer.startConsumers()
        } else {
            logger.info("Not consuming SQS messages as this container is $containerType")
        }
    }

    override fun scheduler(): Scheduler {
        return DynamicScheduler.newJitterSchedule {
            SQS_CONSUMER_ADJUST_INTERVAL_SECONDS + Duration.ofSeconds(randoms.nextLongBetween(1L, 5L))
        }
    }

    override fun doRunOneIteration() {
        if (containerType.runJobs) {
            amazonSqsInitializer.resizeLeasedQueueConsumers()
        }
    }

    override fun stopService() {
        if (containerType.runJobs) {
            amazonSqsInitializer.stopConsumers()
        }
    }
}
