package com.faire.catalogs.persistence.product_based_collections.entities

import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.product_based_collections.ProductBasedCollectionEvent
import kotlin.reflect.KClass

object CatalogsProductBasedCollectionEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbCatalogProductBasedCollection::class,
        DbCatalogProductBasedCollectionItem::class,
    )

    override val entityTokenTypes: Map<TokenType, KClass<out DbEntity>> = mapOf(
        TokenType.PRODUCT_BASED_COLLECTION to DbCatalogProductBasedCollection::class,
        TokenType.PRODUCT_BASED_COLLECTION_ITEM to DbCatalogProductBasedCollectionItem::class,
    )

    override fun configureOther() {
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbCatalogProductBasedCollection,
                    ProductBasedCollectionEvent,
                    PRODUCT_BASED_COLLECTION,
                    >,
                >(),
        )
    }
}
