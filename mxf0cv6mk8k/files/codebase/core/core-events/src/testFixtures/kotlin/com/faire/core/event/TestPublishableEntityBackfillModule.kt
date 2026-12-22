package com.faire.core.event

import com.faire.core.event.integration.EventProcessingServiceApi
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Module
import com.google.inject.util.Modules

object TestPublishableEntityBackfillModule : Module by Modules.override(PublishableEntityBackfillModule)
    .with(
        object : KAbstractModule() {
            override fun configure() {
                bind<EventBackfillClientFactory>().to<FakeEventBackfillClientFactory>()
                bind<EventProcessingServiceApi>().to<FakeEventProcessingServiceApi>()
            }
        },
    )
