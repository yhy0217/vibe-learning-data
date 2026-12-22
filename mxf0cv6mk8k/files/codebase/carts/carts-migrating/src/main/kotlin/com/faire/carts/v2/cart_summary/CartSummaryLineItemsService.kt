package com.faire.carts.v2.cart_summary

import com.faire.address.Country
import com.faire.carts.BuildLineItemsResult
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CheckoutLineItemsBuilderV2
import com.faire.carts.v2.hasFreeShippingFirstOrderIncentive
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.CalculatedOrder
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Retailer
import com.faire.proto.data.TaxDetail
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@TagProductArea(ProductArea.CART)
@Singleton
class CartSummaryLineItemsService @Inject internal constructor(
    private val checkoutLineItemsBuilder: CheckoutLineItemsBuilderV2,
) {
    fun buildLineItems(
        retailer: Retailer,
        currency: CurrencyUnit,
        calculatedOrder: CalculatedOrder,
        useItemTotalTitle: Boolean = false,
        addSubTotalLineItem: Boolean = true,
        useBrandTotalLabel: Boolean = false,
        isBrandCartSummary: Boolean,
        isSideCart: Boolean = false,
        minimumAmountByBrandToken: Map<Token<BRAND>, FaireMoney>,
        estimatedDutiesAndTaxesForBrand: Map<Token<BRAND>, List<TaxDetail>?>,
        totalBrokerageFees: FaireMoney,
        guaranteedDtfBrandTokens: Set<Token<BRAND>>,
        isFaireSourceCart: Boolean = false,
        destinationCountry: Country?,
        // True on PRELOAD when duties/taxes are stale and clients should show a shimmer on those lines.
        isDutiesTaxesFeesLoading: Boolean,
        ddpCoveredDutiesBrandTokens: Set<Token<BRAND>> = setOf(),
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStats>,
    ): BuildLineItemsResult {
        val hasFreeShippingFirstOrderIncentive = calculatedOrder.hasFreeShippingFirstOrderIncentive()
        val brandLineItems = checkoutLineItemsBuilder.buildBrandLineItems(
            calculatedOrder = calculatedOrder,
            displayCurrency = currency,
            useItemTotalTitle = useItemTotalTitle,
            retailer = retailer,
            hasFreeShippingFirstOrderIncentive = hasFreeShippingFirstOrderIncentive,
            isBrandCartSummary = isBrandCartSummary,
            minimumAmountByBrandToken = minimumAmountByBrandToken,
            isFaireSourceCart = isFaireSourceCart,
            ddpCoveredDutiesBrandTokens = ddpCoveredDutiesBrandTokens,
            brandStatsByBrandToken = brandStatsByBrandToken,
        )

        val generalLineItems = checkoutLineItemsBuilder.buildGeneralLineItems(
            retailer = retailer,
            displayCurrency = currency,
            calculatedOrder = calculatedOrder,
            addSubTotalLineItem = addSubTotalLineItem,
            hasFreeShippingFirstOrderIncentive = hasFreeShippingFirstOrderIncentive,
            isBrandCartSummary = isBrandCartSummary,
            isSideCart = isSideCart,
            isCartPage = true,
            minimumAmountByBrandToken = minimumAmountByBrandToken,
            estimatedDutiesAndTaxesForBrand = estimatedDutiesAndTaxesForBrand,
            totalBrokerageFees = totalBrokerageFees,
            guaranteedDtfBrandTokens = guaranteedDtfBrandTokens,
            destinationCountry = destinationCountry,
            isDutiesTaxesFeesLoading = isDutiesTaxesFeesLoading,
            isFaireSourceCart = isFaireSourceCart,
        )

        val totalMoney = calculatedOrder.retailerInstrumentTotal()
        val totalLineItem = checkoutLineItemsBuilder.buildTotalLineItem(
            retailer = retailer,
            totalMoney = totalMoney,
            displayCurrency = currency,
            useBrandTotalLabel = useBrandTotalLabel,
            calculatedOrder = calculatedOrder,
            hasDeferredShippingEstimates = false,
            minimumAmountByBrandToken = minimumAmountByBrandToken,
        )

        return BuildLineItemsResult(
            brandLineItems = brandLineItems,
            generalLineItems = generalLineItems,
            totalLineItem = totalLineItem,
            total = totalMoney,
        )
    }
}
