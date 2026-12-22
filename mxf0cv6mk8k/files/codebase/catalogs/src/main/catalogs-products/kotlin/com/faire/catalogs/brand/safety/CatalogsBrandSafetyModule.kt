package com.faire.catalogs.brand.safety

import com.faire.catalogs.brand.safety.service.CatalogsInternalProductReviewFetcher
import com.faire.catalogs.brand.safety.service.CatalogsProhibitedProductsLifecycleStateRestorer
import com.faire.catalogs.brand.safety.service.InternalProductReviewFetcher
import com.faire.catalogs.brand.safety.service.ProhibitedProductsLifecycleStateRestorer
import com.faire.core.misk.inject.KAbstractModule

object CatalogsBrandSafetyModule : KAbstractModule() {
    override fun configure() {
        bind<InternalProductReviewFetcher>().to<CatalogsInternalProductReviewFetcher>()
        bind<ProhibitedProductsLifecycleStateRestorer>().to<CatalogsProhibitedProductsLifecycleStateRestorer>()
    }
}
