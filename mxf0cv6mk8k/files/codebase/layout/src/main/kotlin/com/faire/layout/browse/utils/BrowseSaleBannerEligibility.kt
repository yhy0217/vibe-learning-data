package com.faire.layout.browse.utils

import com.faire.category.CategoryPathIdentifiers.SALE
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.RecommenderData

/**
 * Sale C1 gating for the mobile simple text banner (grid header): on that page the banner
 * only shows alongside a flash sale or warehouse sale carousel. Used by
 * `BrowseMobileSimpleTextBannerSduiProducerRecommender.finalAdjustment`.
 */
object BrowseSaleBannerEligibility {
    fun isEligible(secondaryIdentifier: String?, allRecommenderData: List<RecommenderData>): Boolean {
        if (secondaryIdentifier != SALE) return true

        return allRecommenderData.any {
            it.type == ComponentType.SMALL_FLASH_SALE_CAROUSEL || it.type == ComponentType.WAREHOUSE_SALE_CAROUSEL
        }
    }
}
