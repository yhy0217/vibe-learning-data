// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.attribute_coverage

import com.faire.brand.homepage_banners.BrandHomepageNotification
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.brand.homepage_banners.BrandHomepageBannerName
import com.faire.webserver.JerseyResourceModule

internal object BrandProductAttributeCoverageModule : KAbstractModule() {
    override fun configure() {
        install(
            object : JerseyResourceModule() {
                override fun configure() {
                    bindResource<BrandProductAttributeCoverageApi>()
                }
            },
        )

        newMapBinder<BrandHomepageBannerName, BrandHomepageNotification>().apply {
            addBinding(BrandHomepageBannerName.TOO_MANY_PRODUCT_OPTIONS_MISSING_GTIN_BANNER)
                .to<TooManyProductOptionsMissingGtinBanner>()
            addBinding(BrandHomepageBannerName.TOO_MANY_PRODUCT_OPTIONS_MISSING_KEY_ATTRIBUTES_BANNER)
                .to<TooManyProductOptionsMissingKeyAttributesBanner>()
        }
    }
}
