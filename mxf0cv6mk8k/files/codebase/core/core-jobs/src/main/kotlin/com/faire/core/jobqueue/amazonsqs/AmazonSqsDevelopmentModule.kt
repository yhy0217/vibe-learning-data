package com.faire.core.jobqueue.amazonsqs

import com.faire.core.executors.FaireExecutors
import com.faire.core.jobqueue.DlxJobManager
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.NoopTicketedJobsModule
import com.faire.core.jobqueue.SeedMapFilter
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.NoopJobQueueModule
import com.google.inject.Provides
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService
import java.util.concurrent.ScheduledExecutorService

/** No-op SQS modules for development. */
object AmazonSqsDevelopmentModule : KAbstractModule() {
    override fun configure() {
        install(JobQueueEmptyMapBindingsModule)
        bind<JobPublisher>().to<ImmediateConsumeJobPublisher>()
        install(NoopTicketedJobsModule)
        install(NoopJobQueueModule)
        bind<DlxJobManager>().to<NoopSqsDlxJobManager>()
        install(InMemorySqsModule)
        bindSet<SeedMapFilter> {
        }
    }

    @Provides
    @Singleton
    @ForSqsConsumers
    internal fun provideAmazonSqsConsumersExecutor(
        faireExecutors: FaireExecutors,
    ): ScheduledExecutorService {
        return faireExecutors.newScheduledThreadPool(
            executorServiceName = "sqs-consumer",
            threadPoolSize = 30,
        )
    }

    @Provides
    @Singleton
    @JobWorkerPool
    internal fun provideWorkerPool(
        faireExecutors: FaireExecutors,
    ): ExecutorService {
        return faireExecutors.newFixedThreadPool("job-worker", 4)
    }
}
