package com.faire.carts.producers

import com.faire.address.Country
import com.faire.carts.allHaveFreeShipping
import com.faire.carts.migrating.CurrencyConversionDisclaimerBuilder
import com.faire.carts.v2.CheckoutLineItemsBuilderV2
import com.faire.carts.v2.hasFreeShippingFirstOrderIncentive
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toCurrencyUnit
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.minus
import com.faire.money.MoneyChanger
import com.faire.orders.CalculatedOrder
import com.faire.proto.carts.CartSummaryResponseV2
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProtoCheckoutShippingAndBanner
import com.faire.proto.data.ProtoCheckoutShippingAndBanner.LightweightShippingDisclaimerType.DISCLAIMER_WITHOUT_CTA
import com.faire.proto.data.ProtoCheckoutShippingAndBanner.LightweightShippingDisclaimerType.DISCLAIMER_WITH_CTA
import com.faire.proto.data.Retailer
import com.faire.proto.data.ShippingMethod
import com.faire.proto.data.TaxDetail
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private val LIGHTWEIGHT_SHIPPING_DISCLAIMER_TYPES = setOf(DISCLAIMER_WITHOUT_CTA, DISCLAIMER_WITH_CTA)

@TagProductArea(ProductArea.CHECKOUT)
@Singleton
internal class CheckoutSummaryCartSummaryBuilder @Inject constructor(
    private val moneyChanger: MoneyChanger,
    private val checkoutLineItemsBuilderV2: CheckoutLineItemsBuilderV2,
    private val currencyConversionDisclaimerBuilder: CurrencyConversionDisclaimerBuilder,
) {
    fun build(
        retailer: Retailer,
        displayCurrency: CurrencyUnit,
        calculatedOrder: CalculatedOrder,
        shippingMethod: ShippingMethod?,
        shippingAndBanner: ProtoCheckoutShippingAndBanner,
        minimumAmountByBrandToken: Map<Token<BRAND>, FaireMoney>,
        showInsiderCheckoutUpsell: Boolean,
        estimatedDutiesAndTaxesForBrand: Map<Token<BRAND>, List<TaxDetail>?>,
        totalBrokerageFees: FaireMoney,
        upfrontDtfBrandTokens: Set<Token<BRAND>>,
        ddpCoveredDutiesBrandTokens: Set<Token<BRAND>>,
        destinationCountry: Country?,
        isDutiesTaxesFeesRefreshEnabled: Boolean,
        useBrandTotalLabel: Boolean,
    ): CartSummaryResponseV2.CartSummary {
        val shippingMethodType = shippingMethod?.type
        val hasFreeShippingFirstOrderIncentive = calculatedOrder.hasFreeShippingFirstOrderIncentive()
        val totalMoney = calculatedOrder.retailerInstrumentTotal()
        val isLightweightShippingDisclaimerEnabled =
            shippingAndBanner.lightweightShippingDisclaimerType in LIGHTWEIGHT_SHIPPING_DISCLAIMER_TYPES

        val brandLineItems = checkoutLineItemsBuilderV2.buildBrandLineItems(
            calculatedOrder = calculatedOrder,
            displayCurrency = displayCurrency,
            retailer = retailer,
            shippingMethodType = shippingMethodType,
            hasFreeShippingFirstOrderIncentive = hasFreeShippingFirstOrderIncentive,
            isBrandCartSummary = false,
            isCheckoutSummary = true,
            minimumAmountByBrandToken = minimumAmountByBrandToken,
            ddpCoveredDutiesBrandTokens = ddpCoveredDutiesBrandTokens,
        )
        val generalLineItems = checkoutLineItemsBuilderV2.buildGeneralLineItems(
            retailer = retailer,
            displayCurrency = displayCurrency,
            calculatedOrder = calculatedOrder,
            shippingMethodType = shippingMethodType,
            showInsiderCheckoutUpsell = showInsiderCheckoutUpsell,
            hasFreeShippingFirstOrderIncentive = hasFreeShippingFirstOrderIncentive,
            isLightweightShippingDisclaimerEnabled = isLightweightShippingDisclaimerEnabled,
            minimumAmountByBrandToken = minimumAmountByBrandToken,
            estimatedDutiesAndTaxesForBrand = estimatedDutiesAndTaxesForBrand,
            totalBrokerageFees = totalBrokerageFees,
            guaranteedDtfBrandTokens = upfrontDtfBrandTokens,
            destinationCountry = destinationCountry,
            isDutiesTaxesFeesLoading = !isDutiesTaxesFeesRefreshEnabled,
            isFaireSourceCart = false,
        )
        val totalLineItem = checkoutLineItemsBuilderV2.buildTotalLineItem(
            retailer = retailer,
            totalMoney = totalMoney,
            displayCurrency = displayCurrency,
            useBrandTotalLabel = useBrandTotalLabel,
            calculatedOrder = calculatedOrder,
            hasDeferredShippingEstimates = calculatedOrder.hasDeferredShippingCostEstimates(),
            minimumAmountByBrandToken = minimumAmountByBrandToken,
        )
        val subTotalMoney = checkoutLineItemsBuilderV2.generalLevelSubtotal(calculatedOrder)
        val retailerCurrency = retailer.currency!!.toCurrencyUnit()!!

        return CartSummaryResponseV2.CartSummary(
            brandLineItems = brandLineItems,
            generalLineItems = generalLineItems,
            totalLineItem = totalLineItem,
            subTotal = moneyChanger.convert(subTotalMoney, displayCurrency),
            total = moneyChanger.convert(totalMoney, displayCurrency),
            chargeableTotal = moneyChanger.convert(totalMoney - calculatedOrder.retailerShippingCost(), displayCurrency),
            disclaimer = currencyConversionDisclaimerBuilder.buildDisclaimer(displayCurrency, retailerCurrency, totalMoney),
            hasFreeShippingForAllBrands = calculatedOrder.allHaveFreeShipping(),
            checkoutBannerMessage = shippingAndBanner.checkoutBannerMessage,
        )
    }
}
