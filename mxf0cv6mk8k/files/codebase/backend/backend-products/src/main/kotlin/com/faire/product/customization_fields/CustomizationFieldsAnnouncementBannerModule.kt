// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.customization_fields

import com.faire.brand.homepage_banners.BrandHomepageNotification
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.brand.homepage_banners.BrandHomepageBannerName
import com.faire.proto.brand.homepage_banners.BrandHomepageBannerName.BRAND_CUSTOMIZATION_FIELDS_ANNOUNCEMENT_BANNER

internal object CustomizationFieldsAnnouncementBannerModule : KAbstractModule() {
    override fun configure() {
        newMapBinder<BrandHomepageBannerName, BrandHomepageNotification>().apply {
            addBinding(BRAND_CUSTOMIZATION_FIELDS_ANNOUNCEMENT_BANNER)
                .to<CustomizationFieldsAnnouncementBanner>()
        }
    }
}
