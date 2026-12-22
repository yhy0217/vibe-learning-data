package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.core.money.dropCentsRoundToNearest
import com.faire.core.money.moneyOf
import com.faire.core.money.sumByFaireMoney
import com.faire.core.money.sumOrZeroOf
import com.faire.core.protos.isGuaranteed
import com.faire.money.MoneyChanger
import com.faire.orders.CalculatedBrandOrdersGroup
import com.faire.orders.CalculatedOrder
import com.faire.orders.isGuaranteedFreeShippingThreshold
import com.faire.proto.data.BrandDiscount
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED
import com.faire.proto.data.EstimatedShippingCostSource
import com.faire.proto.data.EstimatedShippingCostSource.UPM_FAIRE_FUNDED_FLAT_RATE_SHIPPING
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShippingCostEstimate
import com.faire.proto.data.isInsider
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import com.faire.retailers.insider.InsiderFreeShippingEligibility
import org.joda.money.CurrencyUnit

fun List<CalculatedBrandOrdersGroup>.retailerBalance(retailerCurrency: CurrencyUnit): FaireMoney {
    return flatMap { it.brandOrders }.sumByFaireMoney(retailerCurrency) { it.retailerBalance }
}

fun List<CalculatedBrandOrdersGroup>.unnamedDiscount(retailerCurrency: CurrencyUnit): FaireMoney {
    return flatMap { it.brandOrders }.sumByFaireMoney(retailerCurrency) {
        it.retailerItemsDiscountFromUnnamedDiscountPercentage()
    }
}

fun CalculatedOrder.allHaveFreeShipping(): Boolean {
    return brandOrdersGroups.values.all { it.allHaveFreeShipping() }
}

fun CalculatedOrder.getShippingSources(): Set<EstimatedShippingCostSource> {
    return brandOrdersGroups.values
        .flatMap { it.rawShippingEstimates.values }
        .mapNotNullToSet { it?.source }
}

fun CalculatedOrder.hasUpmFaireFundedFlatRateShipping(): Boolean {
    return getShippingSources().contains(UPM_FAIRE_FUNDED_FLAT_RATE_SHIPPING) ||
        brandOrdersGroups.values
            .asSequence()
            .flatMap { it.brandOrders }
            .flatMap { it.shipments }
            .any { it.estimationSource == UPM_FAIRE_FUNDED_FLAT_RATE_SHIPPING }
}

fun CalculatedOrder.allHaveInsiderFreeShipping(): Boolean {
    return brandOrdersGroups.values.all { it.hasInsiderFreeShipping() }
}

fun CalculatedBrandOrdersGroup.allHaveFreeShipping(): Boolean {
    return brandOrders.all { it.freeShippingReason != null }
}

@Deprecated("Use FreeShippingService.getFreeShippingReasonForAmount() instead.")
fun CalculatedBrandOrdersGroup.hasInsiderFreeShipping(): Boolean {
    return brandOrders.all { it.freeShippingReason?.isInsider() == true }
}

fun CalculatedBrandOrdersGroup.hasGuaranteedFreeShipping(): Boolean {
    return brandOrders.all { it.isGuaranteedFreeShippingThreshold() } && brandOrders.isNotEmpty()
}

fun CalculatedBrandOrdersGroup.hasBrandPromoFreeShipping(): Boolean {
    return appliedBrandPromos
        .filter { it.freeShipping == true }
        .any { promo ->
            val isImmediateOnly = promo.shipAvailability == ONLY_IMMEDIATE_PRODUCTS ||
                promo.shipAvailability == ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED
            // Promo only applies to immediate products, so it only provides full free shipping
            // coverage if there are no preorders. Mixed carts still have preorder shipping costs.
            !isImmediateOnly || brandOrders.none { it.isPreorder }
        }
}

fun CalculatedOrder.getUniqueFreeDutiesReason(): BrandOrder.FreeDutiesReason? {
    val distinctFreeDutiesReasons = brandOrdersGroups.values.asSequence()
        .flatMap { it.brandOrders }
        .mapToSet { it.freeDutiesReason }
    return if (distinctFreeDutiesReasons.size == 1) distinctFreeDutiesReasons.single() else null
}

fun CalculatedOrder.totalShippingEstimated(
    moneyChanger: MoneyChanger,
    displayCurrency: CurrencyUnit,
): FaireMoney? {
    val estimates = brandOrdersGroups.values.asSequence()
        .filter { brandOrderGroup ->
            // Include if there is shipping cost OR has Insider free shipping
            // keeps the Standard baseline aligned with what the retailer pays today (including promos), independent of Insider.
            // but exclude brands with brand promo free shipping since the promo provides free shipping regardless of insider
            (!brandOrderGroup.allHaveFreeShipping() || brandOrderGroup.hasInsiderFreeShipping()) &&
                !brandOrderGroup.hasBrandPromoFreeShipping()
        }
        .flatMap { it.rawShippingEstimates.values }
        .filterNotNull()
        .toList()

    return if (estimates.isEmpty()) {
        null
    } else {
        sumOfExpectedCosts(estimates, moneyChanger, retailerCurrency, displayCurrency)
    }
}

/**
 * Computes the residual shipping cost the retailer would pay if Insider were applied:
 * sum the raw shipping cost estimates for brands NOT covered by Insider, excluding any
 * groups that already have free shipping for non-Insider reasons. Uses the same summation
 * and rounding semantics as the Standard baseline to ensure an apples-to-apples comparison.
 */
fun CalculatedOrder.insiderResidualShippingEstimated(
    moneyChanger: MoneyChanger,
    displayCurrency: CurrencyUnit,
    coveredBrandTokens: Set<Token<BRAND>>,
): FaireMoney? {
    val uncoveredBrandOrderGroups = brandOrdersGroups.values
        .filter { it.brandToken !in coveredBrandTokens }
        .filterNot { it.allHaveFreeShipping() }

    // If there are no uncovered groups with non‑free shipping, the residual is zero.
    if (uncoveredBrandOrderGroups.isEmpty()) {
        return moneyOf(0L, displayCurrency)
    }

    // Collect known estimates for uncovered, non‑free groups.
    val estimatesForUncoveredBrands = uncoveredBrandOrderGroups
        .flatMap { it.rawShippingEstimates.values.filterNotNull() }

    // If we have uncovered groups but no known estimates, treat as deferred.
    if (estimatesForUncoveredBrands.isEmpty()) {
        return null
    }

    return sumOfExpectedCosts(
        shippingCostEstimates = estimatesForUncoveredBrands,
        moneyChanger = moneyChanger,
        retailerCurrency = retailerCurrency,
        displayCurrency = displayCurrency,
    )
}

fun CalculatedOrder.preDiscountShippingEstimate(
    moneyChanger: MoneyChanger,
    displayCurrency: CurrencyUnit,
): FaireMoney? {
    val estimate = shippingEstimate()
    return estimate?.let { moneyChanger.convert(it, displayCurrency) }
}

fun CalculatedOrder.getTotalSavedAmount(
    moneyChanger: MoneyChanger,
    displayCurrency: CurrencyUnit,
): FaireMoney {
    val estimate = totalSavedEstimate()
    return moneyChanger.convert(estimate, displayCurrency)
}

fun CalculatedOrder.shippingEstimateCoverByFaireDirectOrder(
    moneyChanger: MoneyChanger,
    displayCurrency: CurrencyUnit,
): FaireMoney? {
    val calculatedBrandOrdersGroups = brandOrdersGroups.values
    val brandTokens = calculatedBrandOrdersGroups.asSequence()
        .flatMap { it.brandOrders }
        .flatMap { it.evaluatedOrderLevelDiscounts }
        .filter { it.type == BrandDiscount.Type.ELEVATE_SIGNUP && it.freeShipping }
        .mapNotNull { it.brandDiscount.brandToken }

    val estimates = calculatedBrandOrdersGroups
        .flatMap { calculatedBrandOrderGroup ->
            calculatedBrandOrderGroup.rawShippingEstimates.values.filter { shippingCostEstimate ->
                val brandToken = shippingCostEstimate?.brandToken
                brandToken != null && brandToken in brandTokens
            }.filterNotNull()
        }

    return if (estimates.isEmpty()) {
        null
    } else {
        sumOfExpectedCosts(estimates, moneyChanger, retailerCurrency, displayCurrency)
    }
}

private fun sumOfExpectedCosts(
    shippingCostEstimates: List<ShippingCostEstimate>,
    moneyChanger: MoneyChanger,
    retailerCurrency: CurrencyUnit,
    displayCurrency: CurrencyUnit,
): FaireMoney {
    // Round each estimate before summing, as OrderShippingCostApplier does, so totals match the order summary.
    val retailerSum = shippingCostEstimates
        .mapNotNull { estimate ->
            val expectedCost = estimate.expectedCost ?: return@mapNotNull null
            // Only estimates are rounded, guaranteed costs are not.
            val roundedCost = if (estimate.source?.isGuaranteed() == true) {
                expectedCost
            } else {
                expectedCost.dropCentsRoundToNearest()
            }
            moneyChanger.convert(roundedCost, retailerCurrency)
        }
        .sumOrZeroOf(retailerCurrency)
    return moneyChanger.convert(retailerSum, displayCurrency)
}

fun CalculatedOrder.insiderCoveredBrandTokens(
    benefitsByBrand: Map<Token<BRAND>, InsiderBrandBenefits>,
    retailerToken: Token<RETAILER>,
    brandSubtotalsAfterBrandLevelDiscounts: Map<Token<BRAND>, FaireMoney>,
    includeBrandsAlreadyFreeForNonInsiderReasons: Boolean = false,
): Set<Token<BRAND>> {
    return brandOrdersGroups.values.mapNotNullToSet { group ->
        val isAllFree = group.allHaveFreeShipping()
        val isAllInsiderFree = group.hasInsiderFreeShipping()
        val hasBrandPromoFreeShipping = group.hasBrandPromoFreeShipping()

        // When building a baseline set, exclude groups already free for non‑Insider reasons to avoid
        // inflating perceived coverage. For mixed‑cart detection and residual calculation we include
        // all brands that would be covered by Insider, even if free due to promos today.
        if (!includeBrandsAlreadyFreeForNonInsiderReasons && isAllFree && !isAllInsiderFree) return@mapNotNullToSet null
        // Also exclude brands that have a brand promo with free shipping, even if the freeShippingReason is Insider
        if (!includeBrandsAlreadyFreeForNonInsiderReasons && hasBrandPromoFreeShipping) return@mapNotNullToSet null

        val benefits = benefitsByBrand[group.brandToken]
        val subtotal = checkNotNull(brandSubtotalsAfterBrandLevelDiscounts[group.brandToken]) {
            "Missing brand subtotal after brand-level discounts for brand token ${group.brandToken}"
        }
        val reason = InsiderFreeShippingEligibility.reasonIfEligible(
            benefits = benefits,
            brandSubtotal = subtotal,
            brandToken = group.brandToken,
            retailerToken = retailerToken,
        )
        val isCovered = reason != null ||
            InsiderFreeShippingEligibility.isEligibleViaApplicableBenefitsFallback(benefits, subtotal)
        if (isCovered) group.brandToken else null
    }
}
