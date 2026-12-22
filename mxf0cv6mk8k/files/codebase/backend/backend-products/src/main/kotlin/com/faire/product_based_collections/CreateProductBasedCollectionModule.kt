package com.faire.product_based_collections

import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.inject.EntitiesModule

object CreateProductBasedCollectionModule : KAbstractModule() {
    override fun configure() {
        bind<InternalProductBasedCollectionPromoService>().to<RealProductBasedCollectionPromoService>()
        install(ProductBasedCollectionPromoServiceModule)
        install(
            EntitiesModule(
                DbProductBasedCollectionPromo::class,
                DbDisplayProduct::class,
                DbDisplayProduct.DbLocalizedData::class,
            ),
        )
    }
}
