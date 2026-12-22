package com.faire.brand_product_tags

import com.faire.catalogs.client.events.BrandProductTagEvent
import com.faire.catalogs.client.events.BrandProductTagRelationEvent
import com.faire.common.TokenType
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.EventPublisherModule
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.product.DbBackendBrandProductTag
import com.faire.product.DbBackendBrandProductTagRelation
import kotlin.reflect.KClass

object BrandProductTagPersistenceModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbBackendBrandProductTag::class,
        DbBackendBrandProductTagRelation::class,
    )

    override val entityTokenTypes: Map<TokenType, KClass<out DbEntity>> = mapOf(
        TokenType.BRAND_PRODUCT_TAG to DbBackendBrandProductTag::class,
    )

    override fun configureOther() {
        install(EventPublisherModule.create<BrandProductTagEvent>())
        install(EventPublisherModule.create<BrandProductTagRelationEvent>())

        install(BatchEventConsumerModule.create<BackendBrandProductTagEventConsumer>())
        install(BatchEventConsumerModule.create<BackendBrandProductTagRelationEventConsumer>())
    }
}
