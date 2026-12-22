package com.faire.core.event

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import java.time.Duration
import kotlin.reflect.KClass

class RealEventPublisherModule : KAbstractModule() {
    override fun configure() {
        bind<EventPublisher>().to<RealEventPublisher>()

        newSetBinder<EventFilter>().apply {
            addBinding().to<MigratingEventsFilter>()
            addBinding().to<ServiceEventsFilter>()
            addBinding().to<ReadOnlyModeTrafficEventsFilter>()
        }

        newMapBinder<KClass<out MigratingEvent>, MultiSourceEventSourceProvider>()

        install(
            AmazonSqsQueueConfig
                .builder<PublishEventJob>()
                .queueName("publish-event")
                .jobPriority(JobPriority.NORMAL)
                .consumersPerWorker(3)
                .handlerClass<PublishEventJobHandler>()
                .maximumAgeOfOldestJob(Duration.ofDays(1L))
                .buildModule(),
        )
    }
}
