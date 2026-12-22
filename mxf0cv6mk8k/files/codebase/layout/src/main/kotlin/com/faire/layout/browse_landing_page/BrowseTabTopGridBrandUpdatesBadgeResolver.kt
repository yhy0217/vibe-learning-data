package com.faire.layout.browse_landing_page

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.server_driven_ui_converters.utils.BrandInsightsTierFormatter
import com.faire.layout.server_driven_ui_converters.utils.BrandUpdatesTier
import com.faire.localization.StringTranslator
import com.faire.retailers.insights.RetailerBrandInsightsFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
class BrowseTabTopGridBrandUpdatesBadgeResolver @Inject internal constructor(
    private val retailerBrandInsightsFetcher: RetailerBrandInsightsFetcher,
    private val brandInsightsTierFormatter: BrandInsightsTierFormatter,
    private val stringTranslator: StringTranslator,
) {
    fun badgeText(retailerToken: Token<RETAILER>): String? {
        val unseenCount = retailerBrandInsightsFetcher.getUnseenUpdatesCount(
            retailerToken = retailerToken,
        ).toInt().takeIf { it > 0 }
        return unseenCount?.toBadgeText()
    }

    private fun Int.toBadgeText(): String? = when (val tier = brandInsightsTierFormatter.classify(this)) {
        BrandUpdatesTier.Low ->
            stringTranslator.get("layout.homepage_brand_insights.updates_count.new_bubble")
        is BrandUpdatesTier.TierPlus -> "${tier.threshold}+"
        null -> null
    }
}
