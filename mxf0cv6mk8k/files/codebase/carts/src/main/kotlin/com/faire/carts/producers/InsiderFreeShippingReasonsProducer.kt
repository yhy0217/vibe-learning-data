package com.faire.carts.producers

import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.Retailer
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.shipments.BrandCartAmounts
import com.faire.shipments.FreeShippingService
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason as ServiceFreeShippingReason
import com.faire.proto.data.FreeShippingReason as SimplifiedFreeShippingReason

private val EXCLUDED_INSIDER_FREE_SHIPPING_REASONS = setOf(
    ServiceFreeShippingReason.INSIDER_MEMBERSHIP_NO_FREE_SHIPPING_WITH_FAIRE_DIRECT,
    ServiceFreeShippingReason.INSIDER_NOT_ELIGIBLE_FOR_OPENING_ORDER_INCENTIVES,
)

@Singleton
internal class InsiderFreeShippingReasonsProducer @Inject internal constructor(
    private val freeShippingService: FreeShippingService,
) : Producer {
    @Produces
    fun produces(
        retailer: Retailer,
        cartBrands: Map<Token<BRAND>, CartBrand>,
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStats>,
        brandPromoCollectionsByBrand: Map<Token<BRAND>, List<BrandPromoCollection>>,
    ): Map<Token<BRAND>, SimplifiedFreeShippingReason> {
        if (cartBrands.isEmpty()) return mapOf()

        val brandCartAmounts = cartBrands.mapNotNull { (brandToken, cartBrand) ->
            val cartAmount = brandStatsByBrandToken[brandToken]?.itemTotal ?: return@mapNotNull null
            cartBrand.toBrandProto() to BrandCartAmounts(
                cartAmount = cartAmount,
                cartAmountAfterBrandLevelDiscounts = cartAmount,
            )
        }.toMap()

        val reasonsByBrand = freeShippingService.getBulkFreeShippingReasonsForAmounts(
            retailer = retailer,
            brandCartAmounts = brandCartAmounts,
            prefetchedBrandPromoCollectionsByBrand = brandPromoCollectionsByBrand,
        )

        return reasonsByBrand.mapNotNull { (brandToken, reasonAndInfo) ->
            if (reasonAndInfo == null) return@mapNotNull null

            val serviceReason = reasonAndInfo.freeShippingReason
            val isInsiderFreeShipping = serviceReason in CoreInsiderBenefitService.ALL_INSIDER_FREE_SHIPPING_REASONS &&
                serviceReason !in EXCLUDED_INSIDER_FREE_SHIPPING_REASONS

            if (isInsiderFreeShipping) brandToken to SimplifiedFreeShippingReason.SELECT_FREE_SHIPPING else null
        }.toMap()
    }
}
