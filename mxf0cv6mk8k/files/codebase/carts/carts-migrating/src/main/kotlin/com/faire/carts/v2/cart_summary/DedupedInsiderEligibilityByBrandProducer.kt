package com.faire.carts.v2.cart_summary

import com.faire.carts.v2.BrandStats
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import com.faire.shipments.BrandCartAmounts
import com.faire.shipments.BrandOrderFreeShippingReasons.INSIDER_FREE_SHIPPING_REASONS
import com.faire.shipments.FreeShippingService
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.INSIDER)
@Singleton
class DedupedInsiderEligibilityByBrandProducer @Inject internal constructor(
    private val freeShippingService: FreeShippingService,
) : Producer {
    @Produces
    fun produce(
        retailer: Retailer,
        brands: Map<Token<BRAND>, Brand>,
        brandStats: Map<Token<BRAND>, BrandStats>,
    ): Map<Token<BRAND>, Boolean> {
        val brandCartAmounts = brands.entries.mapNotNull { (brandToken, brand) ->
            val stats = brandStats[brandToken] ?: return@mapNotNull null
            brand to BrandCartAmounts(
                cartAmount = stats.itemTotal,
                cartAmountAfterBrandLevelDiscounts = stats.itemTotal,
            )
        }.toMap()

        val reasonsByBrand = freeShippingService.getBulkFreeShippingReasonsForAmounts(retailer, brandCartAmounts)

        return brands.keys.associateWith { brandToken ->
            val reasonAndInfo = reasonsByBrand[brandToken] ?: return@associateWith false
            reasonAndInfo.freeShippingReason in INSIDER_FREE_SHIPPING_REASONS
        }
    }
}
