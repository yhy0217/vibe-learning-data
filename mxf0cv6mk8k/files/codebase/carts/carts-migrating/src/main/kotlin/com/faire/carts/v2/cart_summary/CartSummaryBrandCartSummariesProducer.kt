package com.faire.carts.v2.cart_summary

import com.faire.address.Country
import com.faire.brand.promos.BrandPromoDescriptions
import com.faire.brand.promos.BrandPromoDescriptions.BrandPromoDescriptionsRetailer
import com.faire.brand.promos.fromRetailer
import com.faire.carts.hasInsiderFreeShipping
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
import com.faire.common.toCurrencyUnit
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.money.sumOrZeroOf
import com.faire.core.money.unaryMinus
import com.faire.core.protos.strictSingleCatalogBrandFundedPromoOrNull
import com.faire.core.session.CurrentUser
import com.faire.money.MoneyChanger
import com.faire.orders.CalculatedOrder
import com.faire.orders.OrderWithIndividualOrders
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.CartSummaryResponseV2
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Retailer
import com.faire.proto.data.TaxDetail
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@TagProductArea(ProductArea.CART)
@Singleton
class CartSummaryBrandCartSummariesProducer @Inject internal constructor(
    private val checkoutLineItemsBuilder: CheckoutLineItemsBuilderV2,
    private val moneyChanger: MoneyChanger,
    private val currencyConversionDisclaimerBuilder: CurrencyConversionDisclaimerBuilder,
    private val cartSummaryLineItemsService: CartSummaryLineItemsService,
    private val brandPromoDescriptions: BrandPromoDescriptions,
) : Producer {
    @Produces
    fun produce(
        retailer: Retailer,
        @CurrentUser currency: CurrencyUnit,
        orderWithIndividualOrders: OrderWithIndividualOrders,
        brandStats: Map<Token<BRAND>, BrandStats>,
        @CartSummaryIsSideCart isSideCart: Boolean,
        @CartSummaryMinimumAmountByBrandToken minimumAmountByBrandToken: Map<Token<BRAND>, FaireMoney>,
        estimatedDutiesAndTaxesForBrand: Map<Token<BRAND>, List<TaxDetail>?>,
        @CartSummaryBrokerageFeesByBrand brokerageFeesByBrand: Map<Token<BRAND>, FaireMoney>,
        @UpfrontDtfBrandTokens upfrontDtfBrandTokens: Set<Token<BRAND>>,
        @DdpCoveredDutiesBrandTokens ddpCoveredDutiesBrandTokens: Set<Token<BRAND>>,
        destinationCountry: Country?,
        dedupedInsiderEligibleByBrand: Map<Token<BRAND>, Boolean>,
        @IsDutiesTaxesFeesRefreshEnabled isDutiesTaxesFeesRefreshEnabled: Boolean,
        @CartSummaryIsFaireSourceCart isFaireSourceCart: Boolean,
    ): Map<String, CartSummaryResponseV2.BrandCartSummary> {
        val retailerCurrency = retailer.currency?.toCurrencyUnit() ?: CurrencyUnit.USD
        val individualOrders = orderWithIndividualOrders.individualOrders

        if (individualOrders.isEmpty()) {
            return brandStats.entries.associate { entry ->
                val brandToken = entry.key

                val brandCartSummary = buildEmptyBrandCartSummary(
                    retailerCurrency = retailerCurrency,
                    retailer = retailer,
                    brandToken = brandToken,
                    brandName = entry.value.brandName,
                    minimumAmountByBrandToken = minimumAmountByBrandToken,
                )

                brandToken.id to brandCartSummary
            }
        }

        return individualOrders.associateBy(
            { it.brandOrdersGroups.keys.single().id },
            { calculatedOrder ->
                val calculatedBrandOrdersGroup = calculatedOrder.brandOrdersGroups.values.single()
                val brandToken = calculatedOrder.brandOrdersGroups.keys.single()

                val brandBrokerageFees = brokerageFeesByBrand[brandToken] ?: moneyOf(0L, currency)

                val lineItemsResult = cartSummaryLineItemsService.buildLineItems(
                    retailer = retailer,
                    currency = currency,
                    calculatedOrder = calculatedOrder,
                    useItemTotalTitle = true,
                    addSubTotalLineItem = false,
                    useBrandTotalLabel = true,
                    isBrandCartSummary = true,
                    isSideCart = isSideCart,
                    minimumAmountByBrandToken = minimumAmountByBrandToken,
                    estimatedDutiesAndTaxesForBrand = estimatedDutiesAndTaxesForBrand,
                    totalBrokerageFees = brandBrokerageFees,
                    guaranteedDtfBrandTokens = upfrontDtfBrandTokens,
                    destinationCountry = destinationCountry,
                    isDutiesTaxesFeesLoading = !isDutiesTaxesFeesRefreshEnabled,
                    ddpCoveredDutiesBrandTokens = ddpCoveredDutiesBrandTokens,
                    brandStatsByBrandToken = brandStats,
                )

                val total = lineItemsResult.total

                val discount = calculatedBrandOrdersGroup.brandOrders.asSequence()
                    .flatMap { it.evaluatedOrderLevelDiscounts }
                    .filter { it.isAmountBased() }
                    .map { it.retailerAmount }
                    .sumOrZeroOf(calculatedOrder.retailerCurrency)
                val discountTotal = -moneyChanger.convert(discount, currency)
                val hasInsiderFreeShipping = if (calculatedOrder.hasUpmFaireFundedFlatRateShipping()) {
                    false
                } else {
                    dedupedInsiderEligibleByBrand[brandToken] ?: false
                }

                val appliedInsiderFreeShipping = !calculatedOrder.hasUpmFaireFundedFlatRateShipping() &&
                    calculatedBrandOrdersGroup.hasInsiderFreeShipping()

                val appliedBrandPromos = if (isFaireSourceCart && appliedInsiderFreeShipping) {
                    val brandPromoRetailer = BrandPromoDescriptionsRetailer.fromRetailer(retailer)
                    BrandCartSummaryFreeShippingDeduper.dedupeFreeShipping(
                        calculatedBrandOrdersGroup.appliedBrandPromos,
                    ) { promo ->
                        brandPromoDescriptions.getDescription(
                            retailer = brandPromoRetailer,
                            brandPromos = listOf(promo),
                            faireFundedPromo = null,
                            hasInsiderFreeShipping = true,
                        )
                    }
                } else {
                    calculatedBrandOrdersGroup.appliedBrandPromos
                }

                CartSummaryResponseV2.BrandCartSummary(
                    brandToken = calculatedBrandOrdersGroup.brandToken.id,
                    brandName = brandStats.getValue(calculatedBrandOrdersGroup.brandToken).brandName,
                    discountTotal = discountTotal,
                    // for backwards compatibility
                    brandPromo = appliedBrandPromos.strictSingleCatalogBrandFundedPromoOrNull(),
                    brandPromos = appliedBrandPromos,
                    isEligibleForInsider = hasInsiderFreeShipping,
                    total = total,
                    orderSummaryLineItems = lineItemsResult.brandLineItems +
                        lineItemsResult.generalLineItems +
                        lineItemsResult.totalLineItem,
                    disclaimer = currencyConversionDisclaimerBuilder.buildDisclaimer(
                        displayCurrency = currency,
                        retailerCurrency = retailerCurrency,
                        totalMoney = lineItemsResult.total,
                    ),
                    brandCartState = brandStats.getValue(calculatedBrandOrdersGroup.brandToken).brandState,
                )
            },
        )
    }

    private fun buildEmptyBrandCartSummary(
        retailerCurrency: CurrencyUnit,
        retailer: Retailer,
        minimumAmountByBrandToken: Map<Token<BRAND>, FaireMoney>,
        brandToken: Token<BRAND>,
        brandName: String,
    ): CartSummaryResponseV2.BrandCartSummary {
        val zero = moneyOf(0L, retailerCurrency)
        val totalLineItem = checkoutLineItemsBuilder.buildTotalLineItem(
            retailer = retailer,
            totalMoney = zero,
            displayCurrency = retailerCurrency,
            useBrandTotalLabel = true,
            hasDeferredShippingEstimates = false,
            calculatedOrder = CalculatedOrder(
                retailerToken = retailer.token!!.toToken(),
                retailerCurrency = retailerCurrency,
                brandOrdersGroups = mapOf(),
            ),
            minimumAmountByBrandToken = minimumAmountByBrandToken,
        )

        return CartSummaryResponseV2.BrandCartSummary(
            brandToken = brandToken.id,
            brandName = brandName,
            discountTotal = zero,
            brandPromo = null,
            brandPromos = listOf(),
            isEligibleForInsider = false,
            total = zero,
            orderSummaryLineItems = listOf(totalLineItem),
            disclaimer = null,
            brandCartState = BrandCartV2.State.BELOW_MINIMUM,
        )
    }
}
