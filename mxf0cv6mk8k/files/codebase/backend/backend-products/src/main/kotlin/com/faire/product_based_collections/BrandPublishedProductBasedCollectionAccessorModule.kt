package com.faire.product_based_collections

import com.faire.core.misk.inject.KAbstractModule

object BrandPublishedProductBasedCollectionAccessorModule : KAbstractModule() {
    override fun configure() {
        bind<BrandPublishedProductBasedCollectionAccessor>().to<RealBrandPublishedProductBasedCollectionAccessor>()
    }
}
