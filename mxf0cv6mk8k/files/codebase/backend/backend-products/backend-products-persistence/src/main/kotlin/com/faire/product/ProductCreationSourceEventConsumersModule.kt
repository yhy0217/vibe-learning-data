package com.faire.product

import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.misk.inject.KAbstractModule

/**
 * Registers the consumers that replicate `ProductCreationSourceEvent` and
 * `ProductOptionCreationSourceEvent` from catalogs. Extracted from [ProductEntitiesModule] so
 * component tests can install just these consumers via [com.faire.core.event.ServiceEventFixture]
 * without pulling in the rest of [ProductEntitiesModule].
 */
object ProductCreationSourceEventConsumersModule : KAbstractModule() {
    override fun configure() {
        install(SingleEventConsumerModule.create<BackendProductCreationSourceEventConsumer>())
        install(SingleEventConsumerModule.create<BackendProductOptionCreationSourceEventConsumer>())
    }
}
