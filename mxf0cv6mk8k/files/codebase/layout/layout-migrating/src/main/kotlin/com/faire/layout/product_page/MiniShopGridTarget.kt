package com.faire.layout.product_page

import com.faire.core.session.RetailerSessionData
import com.faire.layout.product_page.MoreFromBrandRecommendationService.Companion.PRODUCT_PAGE_MORE_FROM_BRAND_MAX_RESULTS
import com.faire.layout.product_page.MoreFromBrandRecommendationService.Companion.PRODUCT_PAGE_MORE_FROM_BRAND_REDESIGN_MAX_RESULTS
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.typedRequest
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class MiniShopGridTarget @Inject internal constructor(
    private val settings: Settings,
) {
    fun size(context: LayoutCompilerContext): Int {
        val request = context.typedRequest<ProductPageLayoutRequest>()
        val pdpRedesignEnabled = RetailerSessionData.fromSessionData(context.sessionData)
            ?.let { PdpInfoHierarchyRedesignGate.isBelowTheFoldEnabled(settings, it) } ?: false
        val defaultTarget = if (pdpRedesignEnabled && !context.isMobileApp()) {
            PRODUCT_PAGE_MORE_FROM_BRAND_REDESIGN_MAX_RESULTS
        } else {
            PRODUCT_PAGE_MORE_FROM_BRAND_MAX_RESULTS
        }
        return request?.maxResultsForGrid ?: defaultTarget
    }

    private fun LayoutCompilerContext.isMobileApp(): Boolean =
        requestInformation.isIosApp || requestInformation.isAndroidApp
}
