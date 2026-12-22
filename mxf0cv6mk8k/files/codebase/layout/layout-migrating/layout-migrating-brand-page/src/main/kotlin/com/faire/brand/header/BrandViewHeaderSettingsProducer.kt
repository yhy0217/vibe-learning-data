package com.faire.brand.header

import com.faire.brand.seams.BrandPageHeaderSettingsFetcher
import com.faire.brand_view.BrandViewHeaderResponse.HeaderBanner
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.settings.BrandViewSetting.ENABLE_NEW_BRAND_VIEW_HEADER_260826
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
class BrandViewHeaderSettingsProducer @Inject internal constructor(
    private val brandPageHeaderSettingsFetcher: BrandPageHeaderSettingsFetcher,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produce(brand: Brand, brandToken: Token<BRAND>, retailerToken: Token<RETAILER>?): HeaderBanner? {
        if (retailerToken == null || !settings.getAndRecordAssignment(retailerToken, ENABLE_NEW_BRAND_VIEW_HEADER_260826)) {
            return null
        }

        val headerSettings = brandPageHeaderSettingsFetcher.findEnabledHeaderSettings(brandToken) ?: return null

        return HeaderBanner(
            color = headerSettings.color,
            avatarImage = headerSettings.profileImage ?: brand.profileImage,
            coverImage = headerSettings.bannerImage ?: brand.bannerImage,
        )
    }
}
