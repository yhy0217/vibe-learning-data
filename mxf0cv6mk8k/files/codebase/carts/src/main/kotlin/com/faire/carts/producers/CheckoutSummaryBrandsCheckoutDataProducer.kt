package com.faire.carts.producers

import com.faire.carts.v2.checkout_summary.producers.BrandCheckoutTotalsResolver
import com.faire.carts.v2.checkout_summary.producers.CheckoutSummaryRpcResult
import com.faire.carts.v2.checkout_summary.qualifiers.DtfCheckoutDisclaimerByBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.CheckoutSummaryResponseV2.BrandCheckoutData
import com.faire.proto.data.Disclaimer
import com.faire.proto.data.TaxDetail
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

/**
 * Keyed by brand token in the calculated order's brand order, which is also the response's `brandsCheckoutOrder`.
 */
@TagProductArea(ProductArea.CHECKOUT)
@Singleton
internal class CheckoutSummaryBrandsCheckoutDataProducer @Inject constructor(
    private val brandCheckoutTotalsResolver: BrandCheckoutTotalsResolver,
) : Producer {
    @Produces
    fun produce(
        rpcResult: CheckoutSummaryRpcResult,
        @CurrentUser displayCurrency: CurrencyUnit,
        dedupedInsiderEligibleByBrand: Map<Token<BRAND>, Boolean>,
        estimatedDutiesAndTaxesForBrand: Map<Token<BRAND>, List<TaxDetail>?>,
        @DtfCheckoutDisclaimerByBrand dtfCheckoutDisclaimerByBrand: Map<Token<BRAND>, Disclaimer>,
    ): Map<String, BrandCheckoutData> {
        val calculatedOrder = rpcResult.calculatedOrder
        val brandInputsByBrandToken = rpcResult.blockedStateAndBrandInputs.brandInputsByBrandToken
        val authHoldBrandTokens = rpcResult.termsAndAuthHold.authHoldBrandTokens.toSet()
        return calculatedOrder.brandOrdersGroups.map { (brandToken, calculatedBrandOrdersGroup) ->
            val totals = brandCheckoutTotalsResolver.resolve(
                calculatedBrandOrdersGroup = calculatedBrandOrdersGroup,
                retailerCurrency = calculatedOrder.retailerCurrency,
                displayCurrency = displayCurrency,
            )
            val brandInputs = brandInputsByBrandToken[brandToken.id]

            brandToken.id to BrandCheckoutData(
                brandToken = brandToken.id,
                brandName = calculatedBrandOrdersGroup.brandName,
                estimatedShippingTotal = totals.estimatedShippingTotal,
                discountTotal = totals.discountTotal,
                brandPromo = totals.brandPromo,
                brandPromos = totals.brandPromos,
                isEligibleForInsider = dedupedInsiderEligibleByBrand[brandToken] ?: false,
                showInsiderShippingSavings = false,
                overInternationalLimit = brandInputs?.overInternationalLimit,
                importLimit = brandInputs?.importLimit,
                taxNumberRequested = brandInputs?.taxNumberRequested,
                hasAuthHold = brandToken.id in authHoldBrandTokens,
                shareEmailOptInCheckbox = brandInputs?.shareEmailOptInCheckbox,
                cartItemTaxTotals = totals.cartItemTaxTotals,
                shippingTaxTotal = totals.shippingTaxTotal,
                dutiesAndTaxes = estimatedDutiesAndTaxesForBrand[brandToken].orEmpty(),
                checkoutDisclaimers = listOfNotNull(dtfCheckoutDisclaimerByBrand[brandToken]),
            )
        }.toMap()
    }
}
