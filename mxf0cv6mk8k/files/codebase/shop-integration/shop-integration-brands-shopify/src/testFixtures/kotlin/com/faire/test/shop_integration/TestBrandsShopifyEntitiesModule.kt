package com.faire.test.shop_integration

import com.faire.core.event.replication.BlockUpdatingReplicatedEntitiesModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.product.CoreProductsPersistenceModule
import com.faire.shop_integration.BrandsShopifyEntitiesModule
import com.faire.shop_integration.ShopIntegrationCommonEntitiesModule
import com.faire.shop_integration.ShopifyCommonEntitiesModule
import com.google.inject.Provides
import jakarta.inject.Singleton
import kotlin.reflect.KClass

/**
 * Registers the entities of the modules brand Shopify code runs on, without the shop-integration root's.
 */
internal object TestBrandsShopifyEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf()

    override val childPackageModules: Set<AbstractEntitiesModule> = setOf(
        BrandsShopifyEntitiesModule,
        ShopIntegrationCommonEntitiesModule,
        ShopifyCommonEntitiesModule,
    )

    @Provides
    @Singleton
    internal fun providesDisplayableEntityFinders():
        MutableSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>> {
        return mutableSetOf()
    }

    override fun configureOther() {
        install(CoreProductsPersistenceModule)
        install(BlockUpdatingReplicatedEntitiesModule)
    }
}
