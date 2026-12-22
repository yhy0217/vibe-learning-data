package com.faire.core.event.cerger

import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.env.ServiceName
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.CerGerPublishableEntityModule
import com.faire.core.event.EventBus
import com.faire.core.event.PublishableEntityModule
import com.faire.core.event.RealEventPublisherModule
import com.faire.core.event.TestEventsModule
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.DateFormatter
import com.faire.localization.NoopDateFormatter
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.DatabaseSelectorConfig
import com.faire.persistence.DatabaseSelectorModule
import com.faire.persistence.DatabaseType
import com.faire.persistence.GerReplicationJob
import com.faire.persistence.GerReplicationJobType
import com.faire.persistence.GerReplicationListenerModule
import com.faire.persistence.GerReplicationPayload
import com.faire.persistence.bindDbEntity
import com.faire.settings.DefaultSettingsModule
import com.faire.tracer.TestTracerModule
import com.google.inject.util.Modules

/**
 * Wiring shared by both services. The event bus is swapped for [CerGerRolloutEventStream] so that a record crosses a
 * real serialization boundary on its way from the publishing service to the consuming service.
 */
internal object CerGerRolloutBaseModule : KAbstractModule() {
    override fun configure() {
        install(
            Modules.override(TestEventsModule()).with(
                object : KAbstractModule() {
                    override fun configure() {
                        bind<EventBus>().to<CerGerRolloutEventStream>()
                    }
                },
            ),
        )
        install(RealEventPublisherModule())
        install(TestJobPublisherModule())
        install(DefaultSettingsModule())
        install(NoopStringTranslatorModule)
        install(BaseGsonTypeAdapterModule())
        install(TestTracerModule)

        bind<ServiceName>().toInstance(ServiceName("test"))
        bind<DateFormatter>().to<NoopDateFormatter>()
        bind<WireAdapter>().to<UncachedWireAdapter>()
    }
}

/** The publishing service before its rollout. */
internal object CerPublisherModule : KAbstractModule() {
    override fun configure() {
        binder().bindDbEntity<DbCerRolloutWidget>()
        install(PublishableEntityModule<DbCerRolloutWidget>())
    }
}

/**
 * Distinct SQS envelope for [CerGerRolloutMigrationConfiguration]. [CerGerRolloutMigrationConfiguration.gerReplicationJobType]
 * points here so the listener can wrap payloads without a separate Guice binding.
 */
internal data class CerGerRolloutEntityReplicationJob(
    override val payload: GerReplicationPayload,
) : GerReplicationJob()

internal object CerGerRolloutEntityReplicationJobType : GerReplicationJobType {
    override val jobClass: Class<out GerReplicationJob> = CerGerRolloutEntityReplicationJob::class.java

    override fun wrap(payload: GerReplicationPayload): GerReplicationJob = CerGerRolloutEntityReplicationJob(payload)
}

/**
 * The publishing service after its rollout. Generic event replication owns the row, so its listener is what publishes
 * the custom event replication event.
 *
 * Only the listener half of generic event replication is wired: jobs go to [TestJobPublisherModule] rather than a
 * real SQS queue. None of that changes the record this test follows onto the stream.
 */
internal object CerGerPublisherModule : KAbstractModule() {
    override fun configure() {
        binder().bindDbEntity<DbCerGerRolloutWidget>()
        install(CerGerPublishableEntityModule<DbCerGerRolloutWidget>())
        install(DatabaseSelectorModule(DatabaseSelectorConfig(defaultDatabaseType = DatabaseType.MYSQL)))
        install(GerReplicationListenerModule())
    }
}

/** The consuming service before its rollout: side effects only, and no replica row to write. */
internal object CerSideEffectsOnlyConsumerModule : KAbstractModule() {
    override fun configure() {
        install(BatchEventConsumerModule.create<CerWidgetEventConsumer>())
    }
}

/** The consuming service after its rollout. */
internal object CerGerConsumerModule : KAbstractModule() {
    override fun configure() {
        binder().bindDbEntity<DbCerGerRolloutWidgetReplica>()
        install(BatchEventConsumerModule.create<CerGerWidgetEventConsumer>())
    }
}

/**
 * The consuming service after the CER/GER cutover: a plain classic replicating consumer, the same shape the consumer
 * had before generic event replication was introduced. It replicates every event unconditionally and ignores
 * `performCerReplication` entirely.
 */
internal object CerReplicatingConsumerModule : KAbstractModule() {
    override fun configure() {
        binder().bindDbEntity<DbCerGerRolloutWidgetReplica>()
        install(BatchEventConsumerModule.create<CerReplicatingWidgetEventConsumer>())
    }
}
