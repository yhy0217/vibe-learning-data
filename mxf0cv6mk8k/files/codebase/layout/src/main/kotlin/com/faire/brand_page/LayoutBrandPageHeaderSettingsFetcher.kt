package com.faire.brand_page

import com.faire.brand.seams.BrandPageHeaderSettings
import com.faire.brand.seams.BrandPageHeaderSettingsFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Always null until `brand_view_headers` is replicated: every brand reads as having no enabled header settings, so the
 * header uses the brand's own avatar and cover images.
 */
@Singleton
internal class LayoutBrandPageHeaderSettingsFetcher @Inject constructor() : BrandPageHeaderSettingsFetcher {
    override fun findEnabledHeaderSettings(brandToken: Token<BRAND>): BrandPageHeaderSettings? {
        return null
    }
}
