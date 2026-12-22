package com.faire.core.event

import com.faire.core.inject.AssistedFactoryModule
import com.faire.core.inject.build
import com.faire.core.inject.implement
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.assistedinject.FactoryModuleBuilder
import java.time.Duration

/**
 * Helper module providing a factory binding for [StreamEventDispatcher] instances. This contains all the code required
 * to dispatch streaming events to the various bound event consumers.
 */
class StreamEventDispatcherModule : KAbstractModule() {
    override fun configure() {
        install(
            FactoryModuleBuilder()
                .implement<StreamEventDispatcher, RealStreamEventDispatcher>()
                .build<StreamEventDispatcher.Factory>(),
        )

        install(AssistedFactoryModule<BatchEventStreamConsumerDirector.Factory>())
        install(AssistedFactoryModule<EventConsumptionMetricsDirector.Factory>())
        install(AssistedFactoryModule<MultiRegionEventConsumerHelper.Factory>())

        install(DynamoChangeEventTypeAdapterModule)

        install(
            AmazonSqsQueueConfig.builder<EventRetryJob>()
                .queueName("kinesis-event-retry")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<KinesisEventRetryJobHandler>()
                .maxAttempts(10)
                .maximumAgeOfOldestJob(Duration.ofDays(1L))
                .buildModule(),
        )
    }
}
