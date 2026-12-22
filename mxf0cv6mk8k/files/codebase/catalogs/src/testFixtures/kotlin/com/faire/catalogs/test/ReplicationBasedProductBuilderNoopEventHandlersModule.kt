package com.faire.catalogs.test

import com.faire.catalogs.products.ProductCreationEvent
import com.faire.catalogs.products.ProductCreationSourceEvent
import com.faire.catalogs.products.ProductLifecycleStateChangeEvent
import com.faire.catalogs.products.ProductOptionCreationSourceEvent
import com.faire.catalogs.products.ProductOrderabilityCountsEvent
import com.faire.catalogs.products.purchasability.ProductInitialFirstPurchasableAtSetEvent
import com.faire.core.event.NoopEventConsumer.Companion.NoopConsumerModule
import com.faire.core.misk.inject.KAbstractModule

/**
 * Install Noop modules for likely unused events. These events are used for specific cases and _most_ services do
 * not need to handle them. For example, it is objectively incorrect to add [com.faire.catalogs.products.ProductEvent]
 * here.
 *
 * @see ReplicationBasedProductBuilderModule
 */
object ReplicationBasedProductBuilderNoopEventHandlersModule : KAbstractModule() {
    override fun configure() {
        install(NoopConsumerModule<ProductCreationSourceEvent>())
        install(NoopConsumerModule<ProductCreationEvent>())
        install(NoopConsumerModule<ProductLifecycleStateChangeEvent>())
        install(NoopConsumerModule<ProductOptionCreationSourceEvent>())
        install(NoopConsumerModule<ProductInitialFirstPurchasableAtSetEvent>())
        install(NoopConsumerModule<ProductOrderabilityCountsEvent>())
    }
}
