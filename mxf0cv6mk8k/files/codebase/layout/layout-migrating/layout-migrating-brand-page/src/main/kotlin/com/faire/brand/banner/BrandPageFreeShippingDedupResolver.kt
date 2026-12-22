@file:TagProductArea(ProductArea.BRAND_PAGE_HEADER)

package com.faire.brand.banner

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.hasActiveInsiderMembership
import com.faire.proto.data.Brand
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason.GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.Retailer
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.settings.Settings
import com.faire.shipments.FreeShippingService
import com.faire.shipments.InsiderFreeShippingDedupResolver

internal object BrandPageFreeShippingDedupResolver {
    data class Decision(
        val hideBrandPromoFreeShipping: Boolean,
        val suppressInsiderCard: Boolean,
        val hideFaireFundedFreeShipping: Boolean,
    )

    fun resolve(
        retailer: Retailer?,
        brand: Brand,
        freeShippingService: FreeShippingService,
        settings: Settings,
    ): Decision? {
        if (retailer == null) return null
        retailer.token?.toToken<RETAILER>() ?: return null

        val isCandidate = freeShippingService.wouldApplyFreeShippingDedup(retailer, brand)

        val brandToken = brand.token!!.toToken<BRAND>()
        val brands = setOf(brand)
        val winner = if (retailer.hasActiveInsiderMembership()) {
            freeShippingService.getFreeShippingReason(retailer, brands)[brandToken]
        } else {
            freeShippingService.getFreeShippingReasonPreferringBrandPromosForNonInsiders(retailer, brands)[brandToken]
        }
        val winnerIsInsider = winner?.freeShippingReason in CoreInsiderBenefitService.ALL_INSIDER_FREE_SHIPPING_REASONS
        val winnerIsGuaranteedFreeShipping = winner?.freeShippingReason == GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD
        val excludeGuaranteedFreeShipping = InsiderFreeShippingDedupResolver
            .excludeGuaranteedFreeShippingFromDedup(settings)

        return Decision(
            hideBrandPromoFreeShipping = winnerIsInsider,
            suppressInsiderCard = isCandidate && !winnerIsInsider &&
                !(excludeGuaranteedFreeShipping && winnerIsGuaranteedFreeShipping),
            hideFaireFundedFreeShipping = winnerIsInsider,
        )
    }
}
