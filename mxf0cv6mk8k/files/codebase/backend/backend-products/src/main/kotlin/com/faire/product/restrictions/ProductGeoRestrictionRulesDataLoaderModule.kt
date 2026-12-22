package com.faire.product.restrictions

import com.faire.core.misk.inject.KAbstractModule
import com.faire.product_restrictions.ProductGeoRestrictionRules

object ProductGeoRestrictionRulesDataLoaderModule : KAbstractModule() {
    override fun configure() {
        bind<ProductGeoRestrictionRules.DataLoader>().to<BackendProductGeoRestrictionRulesDataLoader>()
    }
}
