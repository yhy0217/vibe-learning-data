package com.faire.core.event

import com.faire.core.event.integration.EventProcessingServiceApi
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.multibindings.OptionalBinder
import kotlin.jvm.java

object DirectEventPublisherModule : KAbstractModule() {
    override fun configure() {
        OptionalBinder.newOptionalBinder(binder(), EventProcessingServiceApi::class.java)
        bind<DirectEventPublisher>()
            .annotatedWith<ForBackfillOnly>()
            .to<EventBackfillDirectEventPublisher>()
    }
}
