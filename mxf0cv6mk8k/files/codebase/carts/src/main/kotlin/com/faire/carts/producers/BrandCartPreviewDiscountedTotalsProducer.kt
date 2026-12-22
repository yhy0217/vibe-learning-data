package com.faire.carts.producers

import com.faire.brand.promos.BrandPromoCollectionFetcher.Companion.BRAND_FUNDED_SHOPWIDE_PROGRAMS
import com.faire.brand.promos.BrandPromoDescriptions.BrandPromoDescriptionsRetailer
import com.faire.brand.promos.BrandPromoDiscountMatcher
import com.faire.brand.promos.FaireFundedPromo
import com.faire.brand.promos.TieredBrandPromoSelector
import com.faire.carts.CartSetting.ENABLE_CART_PROMO_IMPROVEMENTS_260506
import com.faire.carts.v2.BrandStats
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.coerceAtLeast
import com.faire.core.money.computeDiscountAmount
import com.faire.core.money.currencyUnit
import com.faire.core.money.min
import com.faire.core.money.minus
import com.faire.core.money.moneyOf
import com.faire.core.money.sumByFaireMoney
import com.faire.core.session.CurrentUser
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.money.MoneyChanger
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.Type.TIERED
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Offer.DiscountBenefitLevel.ORDER
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
@TagProductArea(ProductArea.CART)
internal class BrandCartPreviewDiscountedTotalsProducer @Inject constructor(
    private val tieredBrandPromoSelector: TieredBrandPromoSelector,
    private val brandPromoDiscountMatcher: BrandPromoDiscountMatcher,
    private val moneyChanger: MoneyChanger,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStats>,
        brandPromoCollectionsByBrandToken: Map<Token<BRAND>, List<BrandPromoCollection>>,
        faireFundedPromosByBrandToken: Map<Token<BRAND>, FaireFundedPromo>,
        brandPromoDescriptionsRetailer: BrandPromoDescriptionsRetailer,
        sessionData: SessionData,
        @CurrentUser currencyUnit: CurrencyUnit,
    ): Map<Token<BRAND>, BrandCartPreviewDiscountedTotals> {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return mapOf()
        val shouldApplyCartPromoImprovements = settings.get(retailerSessionData, ENABLE_CART_PROMO_IMPROVEMENTS_260506)

        return brandStatsByBrandToken.mapValues { (brandToken, brandStats) ->
            val displayItemTotal = brandStats.pricingItemTotal()
            val displayOriginalItemTotal = brandStats.pricingOriginalItemTotal()
            val promoSelectionItemTotal = brandStats.promoSelectionItemTotal()
            val promoSelectionAvailableToShipTotal = brandStats.promoSelectionAvailableToShipTotal()
            // Drop FDR (faire-funded, computed separately below); at most one BRAND_FUNDED_SHOPWIDE
            // row survives upstream per (brand, retailer) via applyTargetedWinsOverBroad + the
            // write-side resolver.
            val brandPromoDiscountAmount = if (shouldApplyCartPromoImprovements) {
                computeTieredDiscount(
                    brandFundedTieredCollections = brandPromoCollectionsByBrandToken[brandToken]
                        ?.filter { it.type == TIERED && it.program in BRAND_FUNDED_SHOPWIDE_PROGRAMS }
                        .orEmpty(),
                    pricingItemTotal = promoSelectionItemTotal,
                    availableToShipTotal = promoSelectionAvailableToShipTotal,
                    currencyUnit = currencyUnit,
                    brandPromoDescriptionsRetailer = brandPromoDescriptionsRetailer,
                )
            } else {
                moneyOf(0L, currencyUnit)
            }

            val faireFundedDiscountAmount = if (shouldApplyCartPromoImprovements) {
                computeFaireFundedDiscount(
                    subtotal = promoSelectionItemTotal,
                    faireFundedPromo = faireFundedPromosByBrandToken[brandToken],
                    currencyUnit = currencyUnit,
                )
            } else {
                moneyOf(0L, currencyUnit)
            }

            BrandCartPreviewDiscountedTotals(
                itemTotal = displayItemTotal,
                originalItemTotal = displayOriginalItemTotal,
                totalAfterAllBrandPromos = (displayItemTotal - brandPromoDiscountAmount - faireFundedDiscountAmount)
                    .coerceAtLeast(0),
            )
        }
    }

    private fun computeTieredDiscount(
        brandFundedTieredCollections: List<BrandPromoCollection>,
        pricingItemTotal: FaireMoney,
        availableToShipTotal: FaireMoney,
        currencyUnit: CurrencyUnit,
        brandPromoDescriptionsRetailer: BrandPromoDescriptionsRetailer,
    ): FaireMoney {
        val zeroDiscount = moneyOf(0L, currencyUnit)
        if (brandFundedTieredCollections.isEmpty()) return zeroDiscount

        val retailerToken = brandPromoDescriptionsRetailer.token
        val appliedPromos = tieredBrandPromoSelector.getSortedAppliedPromosAndSelectionSubtotalUSD(
            retailerToken = retailerToken,
            brandPromoCollections = brandFundedTieredCollections,
            cartItemsAvailableToShipTotal = availableToShipTotal,
            cartItemsTotal = pricingItemTotal,
        )

        return appliedPromos.sumByFaireMoney(currencyUnit) { applied ->
            val promo = applied.appliedBrandPromo ?: return@sumByFaireMoney zeroDiscount
            val promoCollection = applied.appliedBrandPromoCollection ?: return@sumByFaireMoney zeroDiscount

            val matchedPromo = brandPromoDiscountMatcher.matchForRetailer(
                value = promo,
                overrideAndMatchForPromotionalEventType = null,
                updateDescriptions = false,
                retailer = brandPromoDescriptionsRetailer,
            )
            val discountBps = matchedPromo.discountBps

            val retailerSubtotal = tieredBrandPromoSelector.getSubtotalApplicableForDiscount(
                brandPromoCollection = promoCollection,
                cartItemsAvailableToShipTotal = availableToShipTotal,
                cartItemsTotal = pricingItemTotal,
            )

            when {
                discountBps != null && discountBps > 0 -> retailerSubtotal.computeDiscountAmount(discountBps)
                else -> min(getDiscountAmountInRetailerCurrency(promo, currencyUnit), retailerSubtotal)
            }
        }
    }

    private fun getDiscountAmountInRetailerCurrency(
        promo: BrandPromo,
        currencyUnit: CurrencyUnit,
    ): FaireMoney {
        val retailerAmount = promo.discountAmounts.asSequence()
            .mapNotNull { it.discountAmount }
            .firstOrNull { it.currencyUnit() == currencyUnit }

        if (retailerAmount != null) return retailerAmount

        val discountAmountFallback = promo.discountAmount
            ?.takeUnless { (it.amountCents ?: 0L) <= 0L }
            ?: return moneyOf(0L, currencyUnit)

        return moneyChanger.convert(discountAmountFallback, currencyUnit)
    }

    /**
     * Mirrors [com.faire.orders.brand_orders.evaluateDiscounts]: percent- and amount-based brand-level discounts
     * (both brand-funded and faire-funded) evaluate against the same pre-brand-discount item subtotal — they sum
     * additively, not sequentially. Callers pass the subtotal being discounted as `subtotal`:
     * [BrandStats.promoSelectionItemTotal]. They rely on the outer `coerceAtLeast(0)` to mirror the canonical
     * cumulative cap.
     *
     * Order-level promos (FOI is the only one today, set by [FirstOrderIncentiveFaireFundedPromoGenerator]) are
     * excluded here because their discount is distributed across the whole order, not per-brand. Today only
     * `OPENING_ORDER_DISCOUNT`, `FAIRE_DIRECT_SIGN_UP_INCENTIVE`, and `NEW_ARRIVALS_FREE_SHIPPING` leave
     * `discountLevel` null, and they are all intrinsically brand-scoped.
     */
    private fun computeFaireFundedDiscount(
        subtotal: FaireMoney,
        faireFundedPromo: FaireFundedPromo?,
        currencyUnit: CurrencyUnit,
    ): FaireMoney {
        val zeroDiscount = moneyOf(0L, currencyUnit)
        if (faireFundedPromo == null) return zeroDiscount

        if (faireFundedPromo.discountLevel == ORDER) return zeroDiscount

        val percentBps = faireFundedPromo.percentBps
        val amount = faireFundedPromo.amount

        return when {
            percentBps != null && percentBps > 0 -> {
                val discountAmount = subtotal.computeDiscountAmount(percentBps)
                val maxCap = faireFundedPromo.maxPercentageDiscountAmount?.let {
                    moneyChanger.convert(it, currencyUnit)
                }
                if (maxCap != null) min(discountAmount, maxCap) else discountAmount
            }
            amount != null && (amount.amountCents ?: 0L) > 0 -> {
                val discountAmount = moneyChanger.convert(amount, currencyUnit)
                min(discountAmount, subtotal)
            }
            else -> zeroDiscount
        }
    }
}
