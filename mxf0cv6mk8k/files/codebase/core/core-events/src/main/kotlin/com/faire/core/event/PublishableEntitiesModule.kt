package com.faire.core.event

import com.faire.core.event.replication.ReplicatedEntityWriteEnforcerModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.HibernateModule
import org.hibernate.event.spi.EventType
import java.time.Duration
import kotlin.reflect.KClass

internal object PublishableEntitiesModule : KAbstractModule() {
    override fun configure() {
        install(ReplicatedEntityWriteEnforcerModule)

        bind<EntityChangedEventPublishingSupport>().to<RealEntityChangedEventPublishingSupport>()

        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<PublishableEntityChangeEventListener>(EventType.POST_INSERT, EventType.POST_UPDATE)

                // Note: Always bind this set here, even if empty to make sure binding is always satisfied.
                bindSet<PrePublishEventFilter> {
                    to<MigratingReplicatedEntityDoubleReplicationPrePublishEventFilter>()
                    to<MigratingReplicatedEntityInheritanceConfigurationPrePublishEventFilter>()
                    to<MigratingReplicatedEntityVersionPrePublishEventFilter>()
                }
            }
        })
        newMapBinder<KClass<out MigratingEvent>, MultiSourceEventSourceProvider>().apply {}

        install(
            AmazonSqsQueueConfig
                .builder<EntityChangedEventJob>()
                .queueName("entity-changed-event")
                .jobPriority(JobPriority.CRITICAL)
                .handlerClass<EntityChangedEventJobHandler>()
                .jobsPendingPublishPreprocessor<EntityChangedEventJobPreprocessor>()
                .consumersPerWorker(5)
                .jobHandlerProvidesOwnTransactionalGuarantee()
                .maximumAgeOfOldestJob(Duration.ofDays(1L))
                .buildModule(),
        )
    }
}
