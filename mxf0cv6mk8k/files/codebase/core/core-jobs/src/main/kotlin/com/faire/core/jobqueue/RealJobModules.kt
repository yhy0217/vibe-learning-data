package com.faire.core.jobqueue

import com.faire.core.env.ConfigVars
import com.faire.core.env.CoreConfigKey
import com.faire.core.env.Env
import com.faire.core.executors.FaireExecutors
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.jobqueue.amazonsqs.AmazonSqsConsumer
import com.faire.core.jobqueue.amazonsqs.AmazonSqsService
import com.faire.core.jobqueue.amazonsqs.AmazonSqsTaggerTask
import com.faire.core.jobqueue.amazonsqs.ForSqsConsumers
import com.faire.core.jobqueue.amazonsqs.JobWorkerPool
import com.faire.core.misk.inject.InstallOnceModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.delayer.DelayerClient
import com.faire.delayer.GrpcDelayerClient
import com.faire.tasks.TaskConfiguration
import com.faire.tasks.TaskExecutionStrategy
import com.google.inject.Provides
import com.google.inject.assistedinject.FactoryModuleBuilder
import jakarta.inject.Singleton
import org.joda.time.Duration
import java.util.concurrent.ExecutorService
import java.util.concurrent.ScheduledExecutorService

/** Module to enable job consumption */
// TODO(robert.ma): Only install this module if the container consumes jobs.
class RealJobConsumerModule : KAbstractModule() {
    override fun configure() {
        install(FactoryModuleBuilder().build(AmazonSqsConsumer.Factory::class.java))
        install(
            TaskConfiguration.builder<AmazonSqsTaggerTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .runOnce(Duration.standardSeconds(60))
                .buildModule(), // backend has many queues and takes ~30s to create.
        )
    }

    @Provides
    @Singleton
    @ForSqsConsumers
    internal fun provideAmazonSqsConsumersExecutor(
        faireExecutors: FaireExecutors,
    ): ExecutorService {
        return faireExecutors.newCachedThreadPool(
            "sqs-consumer",
        )
    }

    @Provides
    @Singleton
    @ForSqsConsumerDispatch
    internal fun provideAmazonSqsConsumerLeaseExtendingExecutor(
        env: Env,
        faireExecutors: FaireExecutors,
    ): ScheduledExecutorService {
        val executorServiceName = "sqs-consumer-dispatcher"
        return if (env.isProduction) {
            faireExecutors.newScheduledThreadPool(
                executorServiceName = executorServiceName,
                threadPoolSize = 8, // Enough even for busiest workers (backend/search)
            )
        } else {
            faireExecutors.newSingleThreadScheduledExecutor(executorServiceName)
        }
    }

    @Provides
    @Singleton
    @JobWorkerPool
    internal fun provideWorkerPool(
        configVars: ConfigVars,
        faireExecutors: FaireExecutors,
    ): ExecutorService {
        // This effectively dictates how many jobs in total a worker can run in parallel.
        // 1) Since most jobs are I/O heavy, empirically (based on monolith) we can safely run >2x cores.
        // 2) We are starting to impose CPU limit on workers, which will result in fewer "available processors". Coerce to
        //    at least 8 threads which should be enough for everything except the top 3 services, which either have high
        //    CPU limits or `JOBS_WORKER_POOL_SIZE` configured.
        val defaultWorkerPoolSize = (Runtime.getRuntime().availableProcessors() * 3).coerceAtLeast(8)
        val numWorkers = configVars.getIntOrNull(CoreConfigKey.JOBS_WORKER_POOL_SIZE) ?: defaultWorkerPoolSize

        return faireExecutors.newNonContextPropagatingFixedThreadPool(
            executorServiceName = "job-worker",
            threadPoolSize = numWorkers,
            maxThreadPoolQueueSize = configVars.getInt(CoreConfigKey.JOBS_WORKER_THREAD_POOL_QUEUE_SIZE),
        )
    }
}

/**
 * Module to enable job publishing.
 *
 * Remember to install the following modules as well:
 * * [com.faire.core.vendor.amazon.sqs.SqsMessageQueuePublisherModule]: we can't do that here due to a cyclic dependency
 * * `RunningServiceModule<JobQueueService>`: we aren't doing that here as it's needed regardless of whether you use a
 *   real or a fake/no-op [JobQueueService].
 */
internal class BaseRealJobPublisherModule(
    private val useRealTicketedJobs: Boolean,
) : InstallOnceModule() {

    override fun configure() {
        // This is also needed by consumer, but producers are generally also consumers.
        bind<JobQueueService>().to<AmazonSqsService>()
        requireBinding(JobPublisher::class.java)
        if (useRealTicketedJobs) {
            install(RealTicketedJobsModule)
        } else {
            install(NoopTicketedJobsModule)
        }
    }

    @Singleton
    @Provides
    internal fun providesDelayerClient(s2sGrpcClientFactory: S2sGrpcClientFactory): DelayerClient {
        return GrpcDelayerClient(
            s2sGrpcClientFactory.create(
                serviceUrl = "http://delayer-web",
                timeout = Duration.standardSeconds(5),
                skipTransactionCheck = true,
            ),
        )
    }
}

/**
 * Module to enable job publishing.
 *
 * Remember to install the following modules as well:
 * * [com.faire.core.vendor.amazon.sqs.SqsMessageQueuePublisherModule]: we can't do that here due to a cyclic dependency
 * * `RunningServiceModule<JobQueueService>`: we aren't doing that here as it's needed regardless of whether you use a
 *   real or a fake/no-op [JobQueueService].
 */
class RealJobPublisherModule(
    private val useRealTicketedJobs: Boolean,
) : InstallOnceModule() {
    override fun configure() {
        install(BaseRealJobPublisherModule(useRealTicketedJobs))
        bind<JobPublisher>().to<RealJobPublisher>()
    }
}
