package com.faire.core.event

import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.env.ServiceName
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.DateFormatter
import com.faire.localization.NoopDateFormatter
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.bindDbEntity
import com.faire.settings.DefaultSettingsModule
import com.faire.tracer.TestTracerModule

internal object ReplicatedEntityMigratingEventTestModule : KAbstractModule() {
    override fun configure() {
        install(TestEventsModule())
        install(RealEventPublisherModule())
        install(TestJobPublisherModule())
        install(DefaultSettingsModule())
        install(NoopStringTranslatorModule)
        install(BaseGsonTypeAdapterModule())
        install(TestTracerModule)

        bind<ServiceName>().toInstance(ServiceName("test"))
        binder().bindDbEntity<DbTestMigratingPublishableEntity>()
        install(PublishableEntityModule<DbTestMigratingPublishableEntity>())
        binder().bindDbEntity<DbTestImage>()
        binder().bindDbEntity<DbTestReplicatedEntity>()

        bind<DateFormatter>().to<NoopDateFormatter>()
        bind<WireAdapter>().to<UncachedWireAdapter>()
    }
}
