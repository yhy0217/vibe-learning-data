package com.faire.product_based_collections

import com.faire.core.misk.inject.KAbstractModule

object ProductBasedCollectionPromoServiceModule : KAbstractModule() {
    override fun configure() {
        bind<ProductBasedCollectionPromoService>().to<RealProductBasedCollectionPromoService>()

        bindSet<ProductBasedCollectionPromoManager> {
            to<FreeDisplayProductBasedCollectionPromoManager>()
        }
    }
}
