package com.faire.carts

import com.faire.brand.promos.BrandPromoCalculator
import com.faire.brand.promos.BrandPromoStringCalculator
import com.faire.brand.promos.FaireFundedPromo
import com.faire.common.bpsToPercentage
import com.faire.core.money.coerceAtMost
import com.faire.core.money.currencyUnit
import com.faire.core.money.moneyOf
import com.faire.core.money.plus
import com.faire.core.protos.discountAsapOnly
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.FaireFundedPromo.PromoType.EUROPE_BRANDS_FREE_SHIPPING
import com.faire.proto.data.FaireFundedPromo.PromoType.EUROPE_LOCAL_DISCOUNT
import com.faire.proto.data.FaireFundedPromo.PromoType.F14
import com.faire.proto.data.FaireFundedPromo.PromoType.FAIRE_DIRECT_SIGN_UP_INCENTIVE
import com.faire.proto.data.FaireFundedPromo.PromoType.FAIRE_DIRECT_SIGN_UP_INCENTIVE_WITH_FOI
import com.faire.proto.data.FaireFundedPromo.PromoType.FIRST_ORDER_INCENTIVE
import com.faire.proto.data.FaireFundedPromo.PromoType.NEW_ARRIVALS_FREE_SHIPPING
import com.faire.proto.data.FaireFundedPromo.PromoType.OPENING_ORDER_DISCOUNT
import com.faire.proto.data.FaireFundedPromo.PromoType.OPEN_CART_FOLLOWUP_INCENTIVE
import com.faire.proto.data.FaireFundedPromo.PromoType.PROMO_TYPE_UNKNOWN
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Obtains promo and descriptions for Cart screen.
 */
@Singleton
internal class CartPromoDescriptions @Inject internal constructor(
    private val moneyChanger: MoneyChanger,
    private val stringTranslator: StringTranslator,
    private val brandPromoCalculator: BrandPromoCalculator,
    private val brandPromoStringCalculator: BrandPromoStringCalculator,
) {
    fun getActionablePromoText(
        cartAmount: FaireMoney,
        promoCollection: BrandPromoCollection,
        alreadyHasFreeShipping: Boolean,
        faireFundedPromo: FaireFundedPromo?,
        shouldUpdateActionablePromoCopy: Boolean = false,
    ): String? {
        val nextPromoToEarn = brandPromoCalculator.getNextPromoToEarn(cartAmount, promoCollection)
        return nextPromoToEarn?.let { brandPromo ->
            brandPromoStringCalculator.getActionablePromoDescription(
                brandPromo = brandPromo,
                cartAmount = cartAmount,
                alreadyHasFreeShipping = alreadyHasFreeShipping,
                faireFundedPromo = faireFundedPromo,
                shouldUpdateActionablePromoCopyForCartFilterXP = shouldUpdateActionablePromoCopy,
            )
        }
    }

    fun getEarnedPromoText(
        cartAmount: FaireMoney,
        promoCollections: List<BrandPromoCollection>,
        faireFundedPromo: FaireFundedPromo?,
        hasInsiderFreeShipping: Boolean = false,
    ): String? {
        val highestEarnedPromos = promoCollections.mapNotNull {
            brandPromoCalculator.getEarnedPromo(cartAmount, it)
        }

        return when {
            highestEarnedPromos.isNotEmpty() -> getEarnedPromoDescription(
                brandPromos = highestEarnedPromos,
                cartAmount = cartAmount,
                faireFundedPromo = faireFundedPromo,
                hasInsiderFreeShipping = hasInsiderFreeShipping,
            )

            else -> getFaireDiscountText(faireFundedPromo)
        }
    }

    fun getFaireDiscountText(
        faireFundedPromo: FaireFundedPromo?,
    ): String? {
        // Always use the updated text format for opening order discounts and F14 promos
        if (faireFundedPromo?.promoType in setOf(OPENING_ORDER_DISCOUNT, F14)) {
            return stringTranslator.get(
                "cart.promos.percent_off_at_checkout",
                faireFundedPromo!!.percentBps!!.bpsToPercentage(),
            )
        }

        return when (faireFundedPromo?.promoType) {
            OPENING_ORDER_DISCOUNT -> getOpeningOrderDiscountDescription(faireFundedPromo.percentBps!!)
            F14 -> stringTranslator.get(
                "cart.promos.percent_off",
                faireFundedPromo.percentBps!! / 100L,
            )
            PROMO_TYPE_UNKNOWN,
            EUROPE_BRANDS_FREE_SHIPPING,
            FAIRE_DIRECT_SIGN_UP_INCENTIVE,
            FAIRE_DIRECT_SIGN_UP_INCENTIVE_WITH_FOI,
            FIRST_ORDER_INCENTIVE,
            EUROPE_LOCAL_DISCOUNT,
            NEW_ARRIVALS_FREE_SHIPPING,
            OPEN_CART_FOLLOWUP_INCENTIVE,
            null,
            -> null
        }
    }

    private fun getEarnedPromoDescription(
        brandPromos: List<BrandPromo>,
        cartAmount: FaireMoney,
        faireFundedPromo: FaireFundedPromo?,
        hasInsiderFreeShipping: Boolean,
    ): String? {
        val cartCurrency = cartAmount.currencyUnit()
        val brandFundedDiscountBps = brandPromos.sumOf { it.discountBps ?: 0 }
        val faireFundedDiscountBps = faireFundedPromo?.percentBps ?: 0L

        val discountPercent = (brandFundedDiscountBps + faireFundedDiscountBps).coerceAtMost(100_00) / 100.0
        var discountAmount = moneyOf(0, cartCurrency)
        for (brandPromo in brandPromos) {
            val convertedAmount = brandPromo.discountAmount?.let {
                moneyChanger.convert(it, cartCurrency)
            } ?: continue
            discountAmount += convertedAmount
        }
        discountAmount = discountAmount.coerceAtMost(cartAmount)

        val freeShipping = brandPromos.any { it.freeShipping == true } && !hasInsiderFreeShipping
        val asapOnly = brandPromos.any { it.discountAsapOnly() }

        return brandPromoStringCalculator.getEarnedPromoDescription(
            discountPercent = discountPercent,
            discountAmount = discountAmount,
            freeShipping = freeShipping,
            asapOnly = asapOnly,
        )
    }

    private fun getOpeningOrderDiscountDescription(discountBps: Long): String {
        return stringTranslator.get(
            "cart.promos.opening_order_discount",
            discountBps.bpsToPercentage(),
        )
    }
}
