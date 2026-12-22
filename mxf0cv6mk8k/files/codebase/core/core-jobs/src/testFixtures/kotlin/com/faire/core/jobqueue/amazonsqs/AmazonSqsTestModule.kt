package com.faire.core.jobqueue.amazonsqs

import com.faire.common.TestRandomsModule
import com.faire.common.test.ResettableFake
import com.faire.core.encode.Decoder
import com.faire.core.encode.Gzip
import com.faire.core.encode.LZ4
import com.faire.core.env.TestAwsRegionModule
import com.faire.core.executors.FaireExecutors
import com.faire.core.executors.FakeScheduledExecutorService
import com.faire.core.executors.TestFaireExecutors
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.jobqueue.DlxJobManager
import com.faire.core.jobqueue.ForSqsConsumerDispatch
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.NoOpJobDependenciesModule
import com.faire.core.jobqueue.NoOpSessionDataProvider
import com.faire.core.jobqueue.RealJobPublisher
import com.faire.core.jobqueue.SeedMapFilter
import com.faire.core.jobqueue.amazonsqs.TestJob.Companion.TEST_JOB_CONFIG
import com.faire.core.misk.inject.InstallOnceModule
import com.faire.core.session.SessionDataProvider
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.core.vendor.amazon.sqs.SqsMessageQueuePublisherModule
import com.faire.delayer.DelayerClient
import com.google.inject.Provides
import com.google.inject.assistedinject.FactoryModuleBuilder
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService
import java.util.concurrent.ScheduledExecutorService

class AmazonSqsTestModule(
    val jobPublisherClass: Class<out JobPublisher> = RealJobPublisher::class.java,
    val useDirectExecutor: Boolean = true,
    val testJobConfigs: Collection<AmazonSqsQueueConfig<*>> = listOf(TEST_JOB_CONFIG),
    val installNoOpJobDependencies: Boolean = false,
) : InstallOnceModule() {
    override fun configure() {
        install(FactoryModuleBuilder().build(AmazonSqsConsumer.Factory::class.java))
        install(TestRandomsModule())
        install(TestAmazonS3Module)
        install(TestAwsRegionModule())
        for (config in testJobConfigs) {
            install(AmazonSqsQueueInstallerModule(config))
        }
        install(InMemorySqsModule)
        install(JobQueueEmptyMapBindingsModule)
        install(BaseGsonTypeAdapterModule())
        install(SqsMessageQueuePublisherModule())

        newMapBinder<String, Decoder>().apply {
            addBinding(Gzip.contentEncoding).toInstance(Gzip)
            addBinding(LZ4.contentEncoding).toInstance(LZ4)
        }

        bindSet<SeedMapFilter> { }

        bind<JobPublisher>().to(jobPublisherClass)
        bind<DlxJobManager>().to<AmazonSqsDlxJobManager>()

        if (installNoOpJobDependencies) {
            bind<SessionDataProvider>().to<NoOpSessionDataProvider>()
            install(NoOpJobDependenciesModule)
        }

        bind<ScheduledExecutorService>().annotatedWith<ForSqsConsumerDispatch>().to<FakeScheduledExecutorService>()
        bind<FakeScheduledExecutorService>().annotatedWith<ForSqsConsumerDispatch>().to<FakeScheduledExecutorService>()

        bind<DelayerClient>().to<FakeDelayerClient>()

        bindSet<ResettableFake> {
            to<FakeScheduledExecutorService>()
            to<ResettableInMemoryAmazonSqs>()
            to<FakeDelayerClient>()
        }
    }

    @Provides
    @Singleton
    @JobWorkerPool
    internal fun provideJobWorkerPoolExecutor(
        faireExecutors: FaireExecutors,
        testFaireExecutors: TestFaireExecutors,
    ): ExecutorService {
        return if (useDirectExecutor) {
            faireExecutors.newDirectExecutorService("job-worker")
        } else {
            testFaireExecutors.newNonActionScopedFixedThreadPool("job-worker", 1)
        }
    }

    @Provides
    @Singleton
    @ForSqsConsumers
    internal fun provideAmazonSqsConsumersExecutor(faireExecutors: FaireExecutors): ExecutorService {
        return faireExecutors.newCachedThreadPool(
            "sqs-consumer",
        )
    }
}
