package com.faire.carts.v2.cart_summary

import com.faire.address.Country
import com.faire.carts.allHaveFreeShipping
import com.faire.carts.hasUpmFaireFundedFlatRateShipping
import com.faire.carts.migrating.CurrencyConversionDisclaimerBuilder
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CheckoutLineItemsBuilderV2
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryBrokerageFeesByBrand
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryIsFaireSourceCart
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryIsSideCart
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryMinimumAmountByBrandToken
import com.faire.carts.v2.cart_summary.qualifiers.IsDutiesTaxesFeesRefreshEnabled
import com.faire.carts.v2.checkout_summary.qualifiers.DdpCoveredDutiesBrandTokens
import com.faire.carts.v2.checkout_summary.qualifiers.UpfrontDtfBrandTokens
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.minus
import com.faire.core.money.moneyOf
import com.faire.core.money.sumByFaireMoney
import com.faire.core.session.CurrentUser
import com.faire.money.MoneyChanger
import com.faire.orders.OrderWithIndividualOrders
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.CartSummaryResponseV2
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Retailer
import com.faire.proto.data.TaxDetail
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@TagProductArea(ProductArea.CART)
@Singleton
class CartSummaryInternalProducer @Inject internal constructor(
    private val currencyConversionDisclaimerBuilder: CurrencyConversionDisclaimerBuilder,
    private val checkoutLineItemsBuilder: CheckoutLineItemsBuilderV2,
    private val moneyChanger: MoneyChanger,
    private val cartSummaryLineItemsService: CartSummaryLineItemsService,
) : Producer {
    @Produces
    fun produce(
        orderWithIndividualOrders: OrderWithIndividualOrders,
        @CurrentUser currency: CurrencyUnit,
        retailer: Retailer,
        brandStats: Map<Token<BRAND>, BrandStats>,
        @CartSummaryMinimumAmountByBrandToken minimumAmountByBrandToken: Map<Token<BRAND>, FaireMoney>,
        estimatedDutiesAndTaxesForBrand: Map<Token<BRAND>, List<TaxDetail>?>,
        @CartSummaryBrokerageFeesByBrand brokerageFeesByBrand: Map<Token<BRAND>, FaireMoney>,
        @CartSummaryIsFaireSourceCart isFaireSourceCart: Boolean,
        @CartSummaryIsSideCart isSideCart: Boolean,
        destinationCountry: Country?,
        @UpfrontDtfBrandTokens upfrontDtfBrandTokens: Set<Token<BRAND>>,
        @DdpCoveredDutiesBrandTokens ddpCoveredDutiesBrandTokens: Set<Token<BRAND>>,
        @IsDutiesTaxesFeesRefreshEnabled isDutiesTaxesFeesRefreshEnabled: Boolean,
    ): CartSummaryResponseV2.CartSummary {
        val calculatedOrder = orderWithIndividualOrders.mainOrder
        val retailerCurrency = CurrencyUnit.of(retailer.currency)
        val totalBrokerageFees = calculatedOrder.brandOrdersGroups.keys.sumByFaireMoney(currency) { brandToken ->
            brokerageFeesByBrand[brandToken] ?: moneyOf(0L, currency)
        }

        val lineItemsResult = cartSummaryLineItemsService.buildLineItems(
            retailer = retailer,
            currency = currency,
            calculatedOrder = calculatedOrder,
            useBrandTotalLabel = calculatedOrder.brandOrdersGroups.size == 1,
            isBrandCartSummary = false,
            isSideCart = isSideCart,
            minimumAmountByBrandToken = minimumAmountByBrandToken,
            estimatedDutiesAndTaxesForBrand = estimatedDutiesAndTaxesForBrand,
            totalBrokerageFees = totalBrokerageFees,
            isFaireSourceCart = isFaireSourceCart,
            destinationCountry = destinationCountry,
            guaranteedDtfBrandTokens = upfrontDtfBrandTokens,
            isDutiesTaxesFeesLoading = !isDutiesTaxesFeesRefreshEnabled,
            ddpCoveredDutiesBrandTokens = ddpCoveredDutiesBrandTokens,
            brandStatsByBrandToken = brandStats,
        )

        val total = lineItemsResult.total
        val chargeableTotal = calculatedOrder.retailerInstrumentTotal() - calculatedOrder.retailerShippingCost()
        val disclaimer = currencyConversionDisclaimerBuilder.buildDisclaimer(currency, retailerCurrency, total)
        val subTotal = checkoutLineItemsBuilder.generalLevelSubtotal(calculatedOrder)

        val hasFreeShippingForAllBrands = calculatedOrder.allHaveFreeShipping() &&
            !calculatedOrder.hasUpmFaireFundedFlatRateShipping()
        return CartSummaryResponseV2.CartSummary(
            brandLineItems = lineItemsResult.brandLineItems,
            generalLineItems = lineItemsResult.generalLineItems,
            totalLineItem = lineItemsResult.totalLineItem,
            subTotal = moneyChanger.convert(subTotal, currency),
            total = moneyChanger.convert(total, currency),
            chargeableTotal = chargeableTotal,
            disclaimer = disclaimer,
            hasFreeShippingForAllBrands = hasFreeShippingForAllBrands,
        )
    }
}
