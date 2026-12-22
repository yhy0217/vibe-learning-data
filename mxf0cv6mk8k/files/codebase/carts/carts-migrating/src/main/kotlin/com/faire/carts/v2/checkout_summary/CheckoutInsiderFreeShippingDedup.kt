package com.faire.carts.v2.checkout_summary

import com.faire.carts.InsiderCheckoutMessage
import com.faire.carts.hasInsiderFreeShipping
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.orders.CalculatedOrder
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Retailer
import com.faire.shipments.BrandCartAmounts
import com.faire.shipments.BrandOrderFreeShippingReasons.INSIDER_FREE_SHIPPING_REASONS
import com.faire.shipments.FreeShippingService

object CheckoutInsiderFreeShippingDedup {
    private val suppressibleMessageTypes = setOf(
        InformationMessage.Type.INSIDER_ENROLLMENT_UPSELL_WITH_CHECKBOX,
        InformationMessage.Type.INSIDER_UNDER_THRESHOLD,
        InformationMessage.Type.INSIDER_UPSELL,
    )

    fun dropIfSuppressed(
        candidate: InsiderCheckoutMessage?,
        retailer: Retailer,
        brands: Map<Token<BRAND>, Brand>,
        itemTotalByBrand: Map<Token<BRAND>, FaireMoney>,
        calculatedOrder: CalculatedOrder,
        freeShippingService: FreeShippingService,
    ): InsiderCheckoutMessage? = candidate?.takeUnless { insiderCheckoutMessage ->
        shouldSuppressInsiderInformationMessage(
            message = insiderCheckoutMessage.message,
            retailer = retailer,
            brands = brands,
            itemTotalByBrand = itemTotalByBrand,
            hasAnyBrandWithInsiderFreeShippingApplied = calculatedOrder.brandOrdersGroups.values.any { group ->
                group.hasInsiderFreeShipping()
            },
            freeShippingService = freeShippingService,
        )
    }

    fun shouldSuppressInsiderInformationMessage(
        message: InformationMessage,
        retailer: Retailer,
        brands: Map<Token<BRAND>, Brand>,
        itemTotalByBrand: Map<Token<BRAND>, FaireMoney>,
        hasAnyBrandWithInsiderFreeShippingApplied: Boolean,
        freeShippingService: FreeShippingService,
    ): Boolean {
        if (message.type !in suppressibleMessageTypes) return false
        if (
            message.type == InformationMessage.Type.INSIDER_UPSELL &&
            hasAnyBrandWithInsiderFreeShippingApplied
        ) {
            return false
        }

        val brandsWithDedupScenario = brands.filter { (_, brand) ->
            freeShippingService.wouldApplyFreeShippingDedup(retailer, brand)
        }
        if (brandsWithDedupScenario.isEmpty()) return false

        val brandCartAmounts = brands.mapNotNull { (brandToken, brand) ->
            val itemTotal = itemTotalByBrand[brandToken] ?: return@mapNotNull null
            brand to BrandCartAmounts(
                cartAmount = itemTotal,
                cartAmountAfterBrandLevelDiscounts = itemTotal,
            )
        }.toMap()
        if (brandCartAmounts.isEmpty()) return false

        val winnersByBrand = freeShippingService.getBulkFreeShippingReasonsForAmounts(retailer, brandCartAmounts)

        // Keep the message when Insider free shipping still wins for any brand: the upsell remains
        // valuable for that brand even if another brand's free shipping comes from a non-Insider source.
        val anyBrandWinsInsiderFreeShipping = brands.keys.any { brandToken ->
            winnersByBrand[brandToken]?.freeShippingReason in INSIDER_FREE_SHIPPING_REASONS
        }
        if (anyBrandWinsInsiderFreeShipping) return false

        return brandsWithDedupScenario.keys.any { brandToken ->
            val winner = winnersByBrand[brandToken] ?: return@any false
            winner.freeShippingReason !in INSIDER_FREE_SHIPPING_REASONS
        }
    }
}
