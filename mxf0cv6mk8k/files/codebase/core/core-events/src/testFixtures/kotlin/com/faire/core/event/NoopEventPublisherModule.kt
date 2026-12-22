package com.faire.core.event

import com.faire.core.misk.inject.KAbstractModule

object NoopEventPublisherModule : KAbstractModule() {
    override fun configure() {
        bind<EventPublisher>().to<NoopEventPublisher>()
    }
}
