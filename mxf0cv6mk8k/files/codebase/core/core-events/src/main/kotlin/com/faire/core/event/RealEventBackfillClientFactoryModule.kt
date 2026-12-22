package com.faire.core.event

import com.faire.core.misk.inject.KAbstractModule

object RealEventBackfillClientFactoryModule : KAbstractModule() {
    override fun configure() {
        bind<EventBackfillClientFactory>().to<RealEventBackfillClientFactory>()
    }
}
