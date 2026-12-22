package com.faire.carts.v2

import com.faire.address.Country
import com.faire.brand.promos.BrandPromoDiscountMatcher.Companion.MATCHED_DISCOUNT_TYPES
import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.discountMatchType
import com.faire.brand.promos.excludesPreordersFromDiscount
import com.faire.brand.promos.isMarketEvent
import com.faire.carts.CoreCartSetting.UPDATE_ORDER_SUMMARY_BRAND_LINE_ITEM_NAME_WITH_MARGIN_010626
import com.faire.carts.allHaveFreeDuties
import com.faire.carts.allHaveInsiderFreeShipping
import com.faire.carts.hasGuaranteedFreeShipping
import com.faire.carts.hasInsiderFreeShipping
import com.faire.carts.hasUpmFaireFundedFlatRateShipping
import com.faire.carts.migrating.FreeShippingStrikethroughMessageBuilder
import com.faire.carts.preDiscountShippingEstimate
import com.faire.carts.retailerBalance
import com.faire.carts.shippingEstimateCoverByFaireDirectOrder
import com.faire.carts.unnamedDiscount
import com.faire.common.SupportArticle.FAIRE_FUNDED_GUARANTEED_SHIPPING
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.bpsToPercentage
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.money.compareTo
import com.faire.core.money.currencyUnit
import com.faire.core.money.dropCentsRoundToNearest
import com.faire.core.money.isNonZero
import com.faire.core.money.minus
import com.faire.core.money.moneyOf
import com.faire.core.money.plus
import com.faire.core.money.sumByFaireMoney
import com.faire.core.money.sumOrZeroOf
import com.faire.core.money.times
import com.faire.core.money.unaryMinus
import com.faire.core.protos.discountAsapOnly
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.orders.BrandDiscountNameProvider
import com.faire.orders.BrandLevelDiscountCalculator
import com.faire.orders.CalculatedBrandOrder
import com.faire.orders.CalculatedBrandOrdersGroup
import com.faire.orders.CalculatedOrder
import com.faire.orders.EvaluatedBrandDiscount
import com.faire.orders.brand_orders.brand_discount_validators.FashionWeekDiscountTypes.FASHION_WEEK_DISCOUNTS
import com.faire.orders.brand_orders.brand_discount_validators.FirstOrderIncentiveDiscountTypes.FIRST_ORDER_INCENTIVE_DISCOUNTS
import com.faire.orders.brand_orders.brand_discount_validators.FirstOrderIncentiveDiscountTypes.FIRST_ORDER_INCENTIVE_PERCENTAGE_DISCOUNTS
import com.faire.orders.evaluateAndMergeDiscounts
import com.faire.orders.isEveryShipmentGuaranteedOrFree
import com.faire.orders.isGuaranteedFreeShippingThreshold
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.BrandDiscount
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED
import com.faire.proto.data.BrandSpecificCredit
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason.INTERNATIONAL_WELCOME_FREE_SHIPPING
import com.faire.proto.data.LineItemStyle
import com.faire.proto.data.LineItemStyle.SHIPPING_ESTIMATE
import com.faire.proto.data.LineItemStyle.TOTAL
import com.faire.proto.data.OrderSummaryLineItem
import com.faire.proto.data.Retailer
import com.faire.proto.data.ShippingMethod.ShippingMethodType
import com.faire.proto.data.ShippingMethod.ShippingMethodType.FAIRE_FUNDED_GUARANTEED
import com.faire.proto.data.ShippingMethod.ShippingMethodType.INSIDER_UPSELL_SIGN_UP_INCENTIVE
import com.faire.proto.data.ShippingMethod.ShippingMethodType.INSIDER_UPSELL_V2
import com.faire.proto.data.ShippingMethod.ShippingMethodType.INSIDER_UPSELL_V2_PAUSED
import com.faire.proto.data.ShippingMethod.ShippingMethodType.INSIDER_UPSELL_V3_CHURNED_SAVING
import com.faire.proto.data.ShippingMethod.ShippingMethodType.INSIDER_UPSELL_V3_ELIGIBLE_CHURN
import com.faire.proto.data.ShippingMethod.ShippingMethodType.STANDARD
import com.faire.proto.data.ShippingMethod.ShippingMethodType.STANDARD_GUARANTEED
import com.faire.proto.data.TaxDetail
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.retailers.signup_incentive_overlap.FaireDirectRetailerWithFoiChecker
import com.faire.settings.Settings
import com.faire.shipments.faireFundedGuaranteedShipping.FaireFundedGuaranteedShippingEligibilityChecker
import com.faire.shipments.guaranteed_dtf.RetailerUpfrontDtfEligibilityChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting
import org.joda.money.CurrencyUnit
import javax.annotation.PropertyKey

private val SHIPPING_TYPE_FOR_INSIDER_UPSELL = listOf(
    INSIDER_UPSELL_V2,
    INSIDER_UPSELL_V3_ELIGIBLE_CHURN,
    INSIDER_UPSELL_V3_CHURNED_SAVING,
    INSIDER_UPSELL_V2_PAUSED,
    INSIDER_UPSELL_SIGN_UP_INCENTIVE,
)

@Suppress("LargeClass")
@Singleton
class CheckoutLineItemsBuilderV2 @Inject internal constructor(
    private val settings: Settings,
    private val moneyChanger: MoneyChanger,
    private val dateFormatter: DateFormatter,
    private val moneyFormatter: MoneyFormatter,
    private val stringTranslator: StringTranslator,
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
    private val brandDiscountNameProvider: BrandDiscountNameProvider,
    private val faireDirectRetailerWithFoiChecker: FaireDirectRetailerWithFoiChecker,
    private val volumeBasedDiscountService: CoreVolumeBasedDiscountService,
    private val checkoutLineItemsDutiesTaxesFeesService: CheckoutLineItemsDutiesTaxesFeesService,
    private val freeShippingStrikethroughMessageBuilder: FreeShippingStrikethroughMessageBuilder,
    private val combinedDtfsUxResolver: CombinedDtfsUxResolver,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val faireFundedGuaranteedShippingEligibilityChecker: FaireFundedGuaranteedShippingEligibilityChecker,
    private val retailerUpfrontDtfEligibilityChecker: RetailerUpfrontDtfEligibilityChecker,
    private val shipmentSubtotalLineItemsBuilder: ShipmentSubtotalLineItemsBuilder,
) {
    fun buildBrandLineItems(
        calculatedOrder: CalculatedOrder,
        displayCurrency: CurrencyUnit,
        retailer: Retailer,
        shippingMethodType: ShippingMethodType? = null,
        useItemTotalTitle: Boolean = false,
        hasFreeShippingFirstOrderIncentive: Boolean,
        isBrandCartSummary: Boolean,
        isCheckoutSummary: Boolean = false,
        minimumAmountByBrandToken: Map<Token<BRAND>, FaireMoney>,
        isFaireSourceCart: Boolean = false,
        ddpCoveredDutiesBrandTokens: Set<Token<BRAND>> = setOf(),
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStats> = mapOf(),
    ): List<OrderSummaryLineItem> {
        val calculatedBrandOrderGroups = calculatedOrder.brandOrdersGroups.values
        val insiderEligibleBrandCount = calculatedBrandOrderGroups.count { it.hasInsiderFreeShipping() }
        val totalBrandCount = calculatedBrandOrderGroups.size
        val hasMixedInsiderCoverage = insiderEligibleBrandCount in 1 until totalBrandCount
        val isMultiBrand = isMultiBrand(totalBrandCount)
        val hasUpmFaireFundedFlatRateShipping = calculatedOrder.hasUpmFaireFundedFlatRateShipping()
        val isShippingTypeForInsiderUpsell = shippingMethodType in SHIPPING_TYPE_FOR_INSIDER_UPSELL
        val shouldUpdateBrandLineItemNameWithMargin = settings.get(UPDATE_ORDER_SUMMARY_BRAND_LINE_ITEM_NAME_WITH_MARGIN_010626)

        return calculatedOrder.brandOrdersGroups.values.flatMap { calculatedBrandOrderGroup ->
            val brandLevelLineItems = mutableListOf<OrderSummaryLineItem>()

            val itemTotal = moneyChanger.convert(
                calculatedBrandOrderGroup.retailerItemsTotalAfterItemLevelDiscount(),
                displayCurrency,
            )

            if (!isCheckoutSummary && !isFaireSourceCart) {
                brandLevelLineItems.addAll(
                    shipmentSubtotalLineItemsBuilder.build(
                        brandToken = calculatedBrandOrderGroup.brandToken,
                        brandShipments = brandStatsByBrandToken[calculatedBrandOrderGroup.brandToken]?.shipments,
                        displayCurrency = displayCurrency,
                    ),
                )
            }

            val topLevelLineItemStyle = when {
                (isCheckoutSummary || isFaireSourceCart) && shouldUpdateBrandLineItemNameWithMargin ->
                    LineItemStyle.BRAND_NAME_WITH_TOP_MARGIN
                (isCheckoutSummary || isFaireSourceCart) -> LineItemStyle.DEFAULT
                else -> LineItemStyle.SUB_TOTAL
            }

            brandLevelLineItems.add(
                OrderSummaryLineItem(
                    name = if (useItemTotalTitle) {
                        stringTranslator.get("checkout_line_items.item_total")
                    } else {
                        calculatedBrandOrderGroup.brandName
                    },
                    brandToken = calculatedBrandOrderGroup.brandToken.id,
                    value_ = moneyFormatter.format(itemTotal),
                    valueMoney = itemTotal,
                    style = topLevelLineItemStyle,
                ),
            )

            brandLevelLineItems.addAll(
                buildDiscounts(
                    calculatedOrder = calculatedOrder,
                    retailerToken = retailer.token,
                    calculatedBrandOrdersGroups = listOf(calculatedBrandOrderGroup),
                    retailerCurrency = calculatedBrandOrderGroup.retailerCurrency,
                    displayCurrency = displayCurrency,
                    brandLevel = true,
                    hasFreeShippingFirstOrderIncentive = hasFreeShippingFirstOrderIncentive,
                ),
            )

            val shippingCost = calculatedBrandOrderGroup.discountedShippingEstimate()
            val shippingCostBeforeFreeShipping = calculatedBrandOrderGroup
                .sumRawShippingEstimates()?.dropCentsRoundToNearest()
            val convertedShippingCost = shippingCost?.let { moneyChanger.convert(it, displayCurrency) }
            val isOverBrandMinimum = isOverBrandMinimum(
                calculatedBrandOrdersGroup = calculatedBrandOrderGroup,
                brandMinimum = minimumAmountByBrandToken.getValue(calculatedBrandOrderGroup.brandToken),
            )
            val shouldShowBrandSpecificInsiderFreeShippingLine =
                (hasMixedInsiderCoverage || isBrandCartSummary || (isShippingTypeForInsiderUpsell && isMultiBrand)) &&
                    !hasFreeShippingFirstOrderIncentive &&
                    calculatedBrandOrderGroup.hasInsiderFreeShipping() &&
                    !hasUpmFaireFundedFlatRateShipping

            if (shouldShowBrandSpecificInsiderFreeShippingLine) {
                brandLevelLineItems.add(
                    buildInsiderFreeShippingLineItem(
                        brandToken = calculatedBrandOrderGroup.brandToken.id,
                        shippingMoney = null,
                    ),
                )
            }

            val shouldShowResidualBrandShippingLine =
                !shouldShowBrandSpecificInsiderFreeShippingLine &&
                    !hasFreeShippingFirstOrderIncentive &&
                    hasMixedInsiderCoverage &&
                    isShippingTypeForInsiderUpsell &&
                    convertedShippingCost?.isNonZero() == true
            if (shouldShowResidualBrandShippingLine) {
                brandLevelLineItems.add(
                    OrderSummaryLineItem(
                        name = stringTranslator.get("checkout_line_items.estimated_shipping_cost.short"),
                        value_ = moneyFormatter.format(convertedShippingCost),
                        valueMoney = convertedShippingCost,
                        style = SHIPPING_ESTIMATE,
                        brandToken = calculatedBrandOrderGroup.brandToken.id,
                    ),
                )
            }

            // DDP takes precedence over free duties, matching RealFreeDutiesReasonChecker, which
            // resolves DDP first. In practice the two are mutually exclusive: the checker returns a null
            // freeDutiesReason for DDP brands.
            val freeDutiesReason = calculatedBrandOrderGroup.brandOrders.firstNotNullOfOrNull { it.freeDutiesReason }
            when {
                calculatedBrandOrderGroup.brandToken in ddpCoveredDutiesBrandTokens -> addDdpCoveredDuties(
                    lineItems = brandLevelLineItems,
                    brandToken = calculatedBrandOrderGroup.brandToken.id,
                    displayCurrency = displayCurrency,
                )
                freeDutiesReason != null -> addFreeDuties(
                    lineItems = brandLevelLineItems,
                    freeDutiesReason = freeDutiesReason,
                    brandToken = calculatedBrandOrderGroup.brandToken.id,
                    hasFreeShippingFirstOrderIncentive = hasFreeShippingFirstOrderIncentive,
                )
            }

            brandLevelLineItems
        }
    }

    fun buildGeneralLineItems(
        retailer: Retailer,
        displayCurrency: CurrencyUnit,
        calculatedOrder: CalculatedOrder,
        shippingMethodType: ShippingMethodType? = null,
        showInsiderCheckoutUpsell: Boolean = false,
        addSubTotalLineItem: Boolean = true,
        hasFreeShippingFirstOrderIncentive: Boolean,
        isLightweightShippingDisclaimerEnabled: Boolean = false,
        isBrandCartSummary: Boolean = false,
        isSideCart: Boolean = false,
        isCartPage: Boolean = false,
        minimumAmountByBrandToken: Map<Token<BRAND>, FaireMoney>,
        estimatedDutiesAndTaxesForBrand: Map<Token<BRAND>, List<TaxDetail>?> = mapOf(),
        totalBrokerageFees: FaireMoney,
        guaranteedDtfBrandTokens: Set<Token<BRAND>> = setOf(),
        destinationCountry: Country?,
        // True when duties/taxes/fees in this response are stale (e.g. PRELOAD) and
        // clients should render a shimmer.
        isDutiesTaxesFeesLoading: Boolean,
        isFaireSourceCart: Boolean,
    ): List<OrderSummaryLineItem> {
        val retailerCurrency = calculatedOrder.retailerCurrency
        val totalShippingCost = calculatedOrder.discountedShippingEstimate()?.amountCents

        val generalLineItems = mutableListOf<OrderSummaryLineItem>()
        if (addSubTotalLineItem) {
            maybeAddSubTotalLineItem(
                generalLineItems = generalLineItems,
                calculatedOrder = calculatedOrder,
                displayCurrency = displayCurrency,
            )
        }

        generalLineItems.addAll(
            buildDiscounts(
                calculatedOrder = calculatedOrder,
                retailerToken = retailer.token,
                calculatedBrandOrdersGroups = calculatedOrder.brandOrdersGroups.values.toList(),
                retailerCurrency = retailerCurrency,
                displayCurrency = displayCurrency,
                brandLevel = false,
            ),
        )

        maybeAddShippingCostGeneralLineItem(
            calculatedOrder = calculatedOrder,
            generalLineItems = generalLineItems,
            retailer = retailer,
            displayCurrency = displayCurrency,
            totalShippingCost = totalShippingCost,
            showInsiderCheckoutUpsell = showInsiderCheckoutUpsell,
            shippingMethodType = shippingMethodType,
            isLightweightShippingDisclaimerEnabled = isLightweightShippingDisclaimerEnabled,
            hasFreeShippingFirstOrderIncentive = hasFreeShippingFirstOrderIncentive,
            isBrandCartSummary = isBrandCartSummary,
            isSideCart = isSideCart,
            isCartPage = isCartPage,
            minimumAmountByBrandToken = minimumAmountByBrandToken,
            isFaireSourceCart = isFaireSourceCart,
        )

        checkoutLineItemsDutiesTaxesFeesService.addDutiesTaxesFeesLineItems(
            generalLineItems = generalLineItems,
            displayCurrency = displayCurrency,
            retailer = retailer,
            calculatedOrder = calculatedOrder,
            estimatedDutiesAndTaxesForBrand = estimatedDutiesAndTaxesForBrand,
            totalBrokerageFees = totalBrokerageFees,
            isSideCart = isSideCart,
            guaranteedDtfBrandTokens = guaranteedDtfBrandTokens,
            destinationCountry = destinationCountry,
            isLoading = isDutiesTaxesFeesLoading,
        )

        return generalLineItems
    }

    fun generalLevelSubtotal(calculatedOrder: CalculatedOrder): FaireMoney {
        val isFDRetailerWithFOI = faireDirectRetailerWithFoiChecker.isFaireDirectRetailerWithFOI(calculatedOrder.retailerToken)
        return BrandLevelDiscountCalculator
            .brandSubtotalAfterBrandLevelDiscounts(calculatedOrder, isFDRetailerWithFOI)
            .values
            .sumOrZeroOf(calculatedOrder.retailerCurrency)
    }

    /**
     * If the retailer is bucketed for surfacing the free shipping saving and all brand order is insider eligible
     * we should hide the shipping cost general item
     * furthermore, if there is only one brand when above condition is met
     * we should show a special shipping cost general line item
     */
    private fun maybeAddShippingCostGeneralLineItem(
        calculatedOrder: CalculatedOrder,
        generalLineItems: MutableList<OrderSummaryLineItem>,
        retailer: Retailer,
        displayCurrency: CurrencyUnit,
        totalShippingCost: Long?,
        showInsiderCheckoutUpsell: Boolean,
        shippingMethodType: ShippingMethodType?,
        isLightweightShippingDisclaimerEnabled: Boolean,
        hasFreeShippingFirstOrderIncentive: Boolean,
        isBrandCartSummary: Boolean,
        isSideCart: Boolean,
        isCartPage: Boolean,
        minimumAmountByBrandToken: Map<Token<BRAND>, FaireMoney>,
        isFaireSourceCart: Boolean,
    ) {
        if (isFaireSourceCart && calculatedOrder.brandOrdersGroups.isEmpty()) {
            return
        }

        val retailerCurrency = CurrencyUnit.of(retailer.currency)
        maybeAddShippingLineItems(
            retailer = retailer,
            generalLineItems = generalLineItems,
            calculatedOrder = calculatedOrder,
            shippingMethodType = shippingMethodType,
            shippingCost = totalShippingCost,
            retailerCurrency = retailerCurrency,
            displayCurrency = displayCurrency,
            hasFreeShippingFirstOrderIncentive = hasFreeShippingFirstOrderIncentive,
            isLightweightShippingDisclaimerEnabled = isLightweightShippingDisclaimerEnabled,
            isBrandCartSummary = isBrandCartSummary,
            isSideCart = isSideCart,
            isCartPage = isCartPage,
            minimumAmountByBrandToken = minimumAmountByBrandToken,
        )

        // do not show insider checkout upsell if the retailer has free shipping first order incentive
        if (!hasFreeShippingFirstOrderIncentive) {
            maybeAddInsiderCheckoutUpsell(
                generalLineItems = generalLineItems,
                calculatedOrder = calculatedOrder,
                showInsiderCheckoutUpsell = showInsiderCheckoutUpsell,
                shippingMethodType = shippingMethodType,
            )
        }
    }

    private fun addFreeDuties(
        lineItems: MutableList<OrderSummaryLineItem>,
        freeDutiesReason: BrandOrder.FreeDutiesReason,
        brandToken: String? = null,
        hasFreeShippingFirstOrderIncentive: Boolean,
    ) {
        if (!hasFreeShippingFirstOrderIncentive && freeDutiesReason == BrandOrder.FreeDutiesReason.INSIDER_FREE_DUTIES) {
            val name = resolveBasedOnCombinedDtfsUxExperiment(
                controlKey = "checkout.duties_with_insider",
                treatmentKey = "checkout.insider_duties",
            )

            lineItems.add(
                OrderSummaryLineItem(
                    name = name,
                    value_ = stringTranslator.get("invoices.free"),
                    style = LineItemStyle.INSIDER_BENEFIT,
                    lineItemPlacement = excludedFromTotalPlacement,
                    brandToken = brandToken,
                    tooltipText = stringTranslator.get("checkout_line_items.insider_import_duties.tooltip"),
                ),
            )
        } else {
            val tooltipText = stringTranslator.get("checkout_line_items.free_import_duties.tooltip")

            lineItems.add(
                OrderSummaryLineItem(
                    name = stringTranslator.get("invoices.import_duties"),
                    value_ = stringTranslator.get("invoices.free"),
                    style = LineItemStyle.BRAND_PROMO,
                    lineItemPlacement = excludedFromTotalPlacement,
                    tooltipText = tooltipText,
                ),
            )
        }
    }

    /**
     * DDP-whitelisted brands pay duties and import fees themselves, so nothing is estimated for them. Render an
     * explicit $0 line so the retailer can tell "the brand covers this" apart from "we have not estimated duties yet".
     */
    private fun addDdpCoveredDuties(
        lineItems: MutableList<OrderSummaryLineItem>,
        brandToken: String,
        displayCurrency: CurrencyUnit,
    ) {
        val zero = moneyOf(0L, displayCurrency)
        lineItems.add(
            OrderSummaryLineItem(
                name = stringTranslator.get("invoices.import_duties"),
                value_ = moneyFormatter.format(zero),
                valueMoney = zero,
                style = LineItemStyle.BRAND_PROMO,
                brandToken = brandToken,
                lineItemPlacement = excludedFromTotalPlacement,
                tooltipText = stringTranslator.get("checkout_line_items.ddp_import_duties.tooltip"),
            ),
        )
    }

    private val excludedFromTotalPlacement: OrderSummaryLineItem.LineItemPlacement?
        get() = OrderSummaryLineItem.LineItemPlacement.EXCLUDED_FROM_TOTAL
            .takeIf { combinedDtfsUxResolver.isEnabled() }

    private fun maybeAddInsiderCheckoutUpsell(
        generalLineItems: MutableList<OrderSummaryLineItem>,
        calculatedOrder: CalculatedOrder,
        showInsiderCheckoutUpsell: Boolean,
        shippingMethodType: ShippingMethodType?,
    ) {
        val isMultiBrand = isMultiBrand(calculatedOrder.brandOrdersGroups.values.size)
        val isShippingTypeForInsiderUpsell = shippingMethodType in SHIPPING_TYPE_FOR_INSIDER_UPSELL

        // For case of multi-brand checkout and profitability on, we do not want to show upsell benefits on general lines,
        // handled in individual brands in brand level
        if (
            showInsiderCheckoutUpsell &&
            !isMultiBrand &&
            isShippingTypeForInsiderUpsell &&
            !calculatedOrder.hasUpmFaireFundedFlatRateShipping()
        ) {
            generalLineItems.add(
                buildInsiderFreeShippingLineItem(),
            )
        }
    }

    private fun maybeAddShippingLineItems(
        retailer: Retailer,
        generalLineItems: MutableList<OrderSummaryLineItem>,
        calculatedOrder: CalculatedOrder,
        shippingMethodType: ShippingMethodType?,
        shippingCost: Long?,
        retailerCurrency: CurrencyUnit,
        displayCurrency: CurrencyUnit,
        hasFreeShippingFirstOrderIncentive: Boolean,
        isLightweightShippingDisclaimerEnabled: Boolean,
        isBrandCartSummary: Boolean,
        isSideCart: Boolean,
        isCartPage: Boolean,
        minimumAmountByBrandToken: Map<Token<BRAND>, FaireMoney>,
    ) {
        val retailerToken = retailer.token!!.toToken<RETAILER>()
        val allBrandsHaveFreeDuties = calculatedOrder.allHaveFreeDuties()
        val calculatedBrandOrdersGroup = calculatedOrder.brandOrdersGroups.values.toList()
        val brandTokens = calculatedBrandOrdersGroup.mapToSet { it.brandToken }
        val hasInternationalFreeShipping = calculatedOrder.hasInternationalFreeShipping()
        val hasFirstOrderFreeShipping = calculatedOrder.hasFirstOrderFreeShipping()
        val allBrandsHaveInsiderFreeShipping = calculatedBrandOrdersGroup
            .all { it.hasInsiderFreeShipping() }
            && !calculatedOrder.hasUpmFaireFundedFlatRateShipping()
        val itemTotal = calculatedBrandOrdersGroup.sumByFaireMoney(retailerCurrency) { it.retailerGrossItemsAmount() }
        val isShippingTypeForInsiderUpsell = shippingMethodType in SHIPPING_TYPE_FOR_INSIDER_UPSELL

        when {
            hasFreeShippingFirstOrderIncentive -> {
                val preDiscountShippingEstimate = calculatedOrder
                    .preDiscountShippingEstimate(moneyChanger, displayCurrency)
                val freeShippingFirstOrderIncentiveMessage =
                    freeShippingStrikethroughMessageBuilder.strikethroughShippingCostForFreeShippingMessage(
                        shippingCost = preDiscountShippingEstimate,
                        displayCurrency = displayCurrency,
                    )

                generalLineItems.add(
                    OrderSummaryLineItem(
                        name = stringTranslator.get("checkout_line_items.welcome_free_shipping"),
                        value_ = freeShippingFirstOrderIncentiveMessage,
                        style = LineItemStyle.FAIRE_PROMO,
                    ),
                )
            }

            hasInternationalFreeShipping && !allBrandsHaveFreeDuties -> {
                // For international welcome offers we hide the free shipping promo for all brand summaries
                generalLineItems.add(
                    OrderSummaryLineItem(
                        name = stringTranslator.get("checkout_line_items.welcome_offer"),
                        value_ = stringTranslator.get("checkout_line_items.free_shipping"),
                        style = LineItemStyle.FREE_SHIPPING,
                    ),
                )
            }

            calculatedOrder.brandOrdersGroups.isNotEmpty() &&
                calculatedOrder.allHaveInsiderFreeShipping() &&
                !isShippingTypeForInsiderUpsell &&
                !isBrandCartSummary -> {
                generalLineItems.add(
                    buildInsiderFreeShippingLineItem(brandToken = null, shippingMoney = null),
                )
            }

            !calculatedOrder.everyBrandHasFreeShippingBrandPromo() -> {
                if (!isShippingTypeForInsiderUpsell) {
                    val isMultiBrand = isMultiBrand(calculatedBrandOrdersGroup.size)
                    val faireDirectBrandToken = calculatedOrder.brandOrdersGroups.values.asSequence()
                        .flatMap { it.brandOrders }
                        .flatMap { it.evaluatedOrderLevelDiscounts }
                        .firstOrNull { it.type == BrandDiscount.Type.ELEVATE_SIGNUP }
                        ?.brandDiscount
                        ?.brandToken
                    val hasFaireDirectOrder = faireDirectBrandToken != null

                    if (hasFaireDirectOrder && shippingCost != null) {
                        val shippingEstimateCoverByFaireDirectOrder = calculatedOrder
                            .shippingEstimateCoverByFaireDirectOrder(moneyChanger, displayCurrency)
                        if (shippingEstimateCoverByFaireDirectOrder?.isNonZero() == true) {
                            val zeroShipping = FaireMoney(0L, displayCurrency.code)
                            val fdFreeShippingLine = OrderSummaryLineItem(
                                name = stringTranslator.get("checkout_line_items.referral_free_shipping"),
                                value_ = moneyFormatter.format(zeroShipping),
                                valueMoney = zeroShipping,
                                strikethroughValueMoney = shippingEstimateCoverByFaireDirectOrder,
                                style = LineItemStyle.BRAND_PROMO,
                            )

                            val indexOfFaireDirectDiscount = generalLineItems.indexOfLast { it.brandToken == faireDirectBrandToken }
                            val fdDiscountLineExist = indexOfFaireDirectDiscount != -1

                            // add a line item to show that the shipping price for Faire Direct order is fully covered
                            if (fdDiscountLineExist && faireDirectRetailerWithFoiChecker.isFaireDirectRetailerWithFOI(retailerToken)) {
                                val indexToInsertFdFreeShippingLineNextToFdDiscount = indexOfFaireDirectDiscount + 1
                                generalLineItems.add(
                                    index = indexToInsertFdFreeShippingLineNextToFdDiscount,
                                    element = fdFreeShippingLine,
                                )
                            } else {
                                generalLineItems.add(fdFreeShippingLine)
                            }

                            if (shippingCost == 0L) return
                        }
                    }

                    val retailerHasAddress = retailer.defaultShippingAddress != null || retailer.address != null
                    val isGuaranteedFreeShippingThreshold = calculatedOrder
                        .isGuaranteedFreeShippingThreshold()

                    val isEveryShipmentGuaranteedOrFree = calculatedOrder.isEveryShipmentGuaranteedOrFree()
                        && shippingCost != null
                    val isEstimatedShipping = !isEveryShipmentGuaranteedOrFree

                    val isOrderForSingleBrand = calculatedOrder.brandOrdersGroups.keys.distinct().size == 1
                    val isOverBrandMinimum = if (isOrderForSingleBrand) {
                        isOverBrandMinimum(calculatedOrder, minimumAmountByBrandToken)
                    } else {
                        true
                    }
                    val shouldShowSideCartEstimatedShipping = if (isSideCart) {
                        isOverBrandMinimum
                    } else {
                        false
                    }

                    val shouldShowTbdEstimatedShippingUnderBrandMinimum = !(isEveryShipmentGuaranteedOrFree || isOverBrandMinimum)
                    val shippingMoney = if (shouldShowTbdEstimatedShippingUnderBrandMinimum) {
                        null
                    } else {
                        getShippingMoney(
                            shippingCost = shippingCost,
                            retailerCurrency = retailerCurrency,
                            displayCurrency = displayCurrency,
                            retailerHasAddress = retailerHasAddress,
                        )
                    }
                    val shippingValue = if (shouldShowTbdEstimatedShippingUnderBrandMinimum) {
                        stringTranslator.get("checkout_line_items.tbd")
                    } else {
                        getShippingValue(
                            shippingCost = shippingCost,
                            shippingMoney = shippingMoney,
                            retailerHasAddress = retailerHasAddress,
                        )
                    }

                    val isRetailerOnFaireFundedShipping = isEstimatedShipping && (
                        faireFundedGuaranteedShippingEligibilityChecker
                            .isRetailerOnGuaranteedFaireFundedShipping(retailerToken) ||
                            faireFundedGuaranteedShippingEligibilityChecker
                                .isRetailerOnFlatRateFaireFundedGuaranteedShipping(retailerToken)
                        )
                    val useFaireFundedShippingCartCopy = isCartPage && isRetailerOnFaireFundedShipping

                    val shippingName = when {
                        useFaireFundedShippingCartCopy ->
                            stringTranslator.get("checkout_line_items.shipping")
                        brandTokens.isNotEmpty() && allBrandsHaveInsiderFreeShipping ->
                            stringTranslator.get("checkout_line_items.shipping")
                        hasFirstOrderFreeShipping -> stringTranslator.get("checkout_line_items.first_order_shipping")
                        isEstimatedShipping ->
                            stringTranslator.get("checkout_line_items.estimated_shipping_cost.short")

                        else -> stringTranslator.get("checkout_line_items.shipping")
                    }
                    val hasDeferredShippingEstimates = calculatedOrder.hasDeferredShippingCostEstimates()
                    val isInsiderShippingBenefit = brandTokens.isNotEmpty() && allBrandsHaveInsiderFreeShipping

                    val shippingStyle = when {
                        isEstimatedShipping ->
                            SHIPPING_ESTIMATE
                        !isBrandCartSummary ->
                            LineItemStyle.DEFAULT
                        isInsiderShippingBenefit ->
                            LineItemStyle.INSIDER_BENEFIT
                        // TODO(FD-217661): Adjust logic for multi-brand
                        shippingCost == 0L && isGuaranteedFreeShippingThreshold && !isMultiBrand ->
                            LineItemStyle.BRAND_FREE_SHIPPING_THRESHOLD
                        shippingCost == 0L && hasFaireDirectOrder -> LineItemStyle.BRAND_PROMO
                        shippingCost == 0L && !hasDeferredShippingEstimates ->
                            LineItemStyle.FREE_SHIPPING
                        isLightweightShippingDisclaimerEnabled && !isEveryShipmentGuaranteedOrFree -> SHIPPING_ESTIMATE

                        else -> LineItemStyle.DEFAULT
                    }

                    val shouldAddLineItem = (!isBrandCartSummary || !isInsiderShippingBenefit)
                        && !(isSideCart && !shouldShowSideCartEstimatedShipping)
                    if (shouldAddLineItem) {
                        val shippingTooltip = when {
                            useFaireFundedShippingCartCopy -> null
                            isEstimatedShipping ->
                                stringTranslator.get("checkout_line_items.estimated_shipping_cost.tooltip")
                            (shippingCost == 0L || isEveryShipmentGuaranteedOrFree || !retailerHasAddress)
                                && !isGuaranteedFreeShippingThreshold -> null
                            shippingCost == null ->
                                stringTranslator.get("checkout_line_items.shipping_cost_checkout")
                            isGuaranteedFreeShippingThreshold
                                && !allBrandsHaveInsiderFreeShipping
                                && !isMultiBrand ->
                                getFreeShippingThresholdCheckoutTooltip(calculatedOrder)
                            else -> stringTranslator.get("checkout.shipping_method.standard.description")
                        }

                        generalLineItems.add(
                            OrderSummaryLineItem(
                                name = shippingName,
                                value_ = shippingValue,
                                // we show the value_ if the valueMoney is null on mobile app
                                valueMoney = shippingMoney,
                                tooltipText = shippingTooltip,
                                popoverMessage = getFaireFundedGuaranteedShippingPopoverMessage(
                                    shippingMethodType = shippingMethodType,
                                    calculatedOrder = calculatedOrder,
                                ),
                                style = shippingStyle,
                                isLoading = hasDeferredShippingEstimates,
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun maybeAddSubTotalLineItem(
        generalLineItems: MutableList<OrderSummaryLineItem>,
        calculatedOrder: CalculatedOrder,
        displayCurrency: CurrencyUnit,
    ) {
        val subTotalMoney = generalLevelSubtotal(calculatedOrder)
        generalLineItems.add(
            OrderSummaryLineItem(
                name = stringTranslator.get("checkout_line_items.subtotal"),
                value_ = moneyFormatter.format(moneyChanger.convert(subTotalMoney, displayCurrency)),
                valueMoney = moneyChanger.convert(subTotalMoney, displayCurrency),
                style = LineItemStyle.SUB_TOTAL,
            ),
        )
    }

    private fun getFaireFundedGuaranteedShippingPopoverMessage(
        shippingMethodType: ShippingMethodType?,
        calculatedOrder: CalculatedOrder,
    ): OrderSummaryLineItem.LineItemMessage? {
        if (shippingMethodType != null && shippingMethodType !in setOf(FAIRE_FUNDED_GUARANTEED, STANDARD, STANDARD_GUARANTEED)) return null
        val allBrandsAreFaireFundedGuaranteed = calculatedOrder.brandOrdersGroups.values
            .all { brandGroup ->
                brandGroup.brandOrders
                    .asSequence()
                    .flatMap { it.shipments.asSequence() }
                    .any { it.isUpmarketPlusFaireFundedGuaranteedShipping() }
            }
        if (!allBrandsAreFaireFundedGuaranteed) return null

        return OrderSummaryLineItem.LineItemMessage(
            message = stringTranslator.get("checkout_line_items.shipping_cost_checkout_faire_funded_fixed"),
            ctaText = stringTranslator.get("checkout.shipping_method.guaranteed.cta"),
            ctaUrl = buildFaireFundedGuaranteedShippingArticleUrl(),
        )
    }

    private fun buildFaireFundedGuaranteedShippingArticleUrl(): String {
        return urlFactoryBuilderProvider.get()
            .build(viewOnTheWeb = true)
            .supportArticle(FAIRE_FUNDED_GUARANTEED_SHIPPING)
            .toString()
    }

    @VisibleForTesting
    internal fun getShippingValue(
        shippingCost: Long?,
        shippingMoney: FaireMoney?,
        retailerHasAddress: Boolean,
    ): String {
        return when {
            shippingCost == null -> stringTranslator.get("checkout_line_items.tbd")
            shippingCost == 0L -> stringTranslator.get("checkout_line_items.free")
            !retailerHasAddress -> stringTranslator.get("checkout_line_items.tbd")
            else -> moneyFormatter.format(shippingMoney!!)
        }
    }

    @VisibleForTesting
    internal fun getShippingMoney(
        shippingCost: Long?,
        retailerCurrency: CurrencyUnit,
        displayCurrency: CurrencyUnit,
        retailerHasAddress: Boolean,
    ): FaireMoney? {
        if (!retailerHasAddress) {
            return null
        }
        return if (shippingCost != 0L) {
            shippingCost?.let { cost ->
                moneyChanger.convert(moneyOf(cost, retailerCurrency), displayCurrency)
            }
        } else {
            null
        }
    }

    fun buildTotalLineItem(
        retailer: Retailer,
        totalMoney: FaireMoney,
        displayCurrency: CurrencyUnit,
        useBrandTotalLabel: Boolean,
        calculatedOrder: CalculatedOrder,
        hasDeferredShippingEstimates: Boolean,
        minimumAmountByBrandToken: Map<Token<BRAND>, FaireMoney>,
    ): OrderSummaryLineItem {
        val retailerCurrency = CurrencyUnit.of(retailer.currency)
        val isInSimplifiedCheckoutXp = retailer.token != null

        val totalLabel = when {
            combinedDtfsUxResolver.isEnabled() -> stringTranslator.get("orders.order_total")
            isInSimplifiedCheckoutXp -> stringTranslator.get("checkout.total")
            useBrandTotalLabel -> stringTranslator.get("checkout.brand_total")
            else -> stringTranslator.get("checkout.order_total")
        }

        val labelCurrency = if (retailerCurrency != displayCurrency) " ($displayCurrency)*" else ""

        val convertedTotal = moneyChanger.convert(
            totalMoney - streamlinedDutiesTaxesFeesShownBelowTotal(retailer, calculatedOrder),
            displayCurrency,
        )
        val displayedShippingCost = calculatedOrder.discountedShippingEstimate()?.let {
            moneyChanger.convert(it, displayCurrency)
        } ?: FaireMoney(0L, displayCurrency.code)
        val displayedTotal = if (!isOverBrandMinimum(calculatedOrder, minimumAmountByBrandToken)) {
            convertedTotal - displayedShippingCost
        } else {
            convertedTotal
        }
        return OrderSummaryLineItem(
            name = totalLabel + labelCurrency,
            value_ = moneyFormatter.format(displayedTotal),
            valueMoney = displayedTotal,
            style = TOTAL,
            isLoading = hasDeferredShippingEstimates,
        )
    }

    private fun streamlinedDutiesTaxesFeesShownBelowTotal(
        retailer: Retailer,
        calculatedOrder: CalculatedOrder,
    ): FaireMoney {
        val retailerToken = retailer.token?.toToken<RETAILER>()
        if (retailerToken == null || !retailerUpfrontDtfEligibilityChecker.isStreamlinedDtfEnabledForRetailer(retailerToken)) {
            return moneyOf(0L, calculatedOrder.retailerCurrency)
        }
        return calculatedOrder.brandOrdersGroups.values
            .flatMap { it.brandOrders }
            .sumByFaireMoney(calculatedOrder.retailerCurrency) { it.retailerUpfrontDutiesTaxesAndFeesAmount() }
    }

    private fun strikethroughShippingCostForFreeShippingMessage(
        calculatedOrder: CalculatedOrder,
        moneyChanger: MoneyChanger,
        displayCurrency: CurrencyUnit,
    ): String {
        val preDiscountShippingEstimate = calculatedOrder.preDiscountShippingEstimate(
            moneyChanger = moneyChanger,
            displayCurrency = displayCurrency,
        )
        return freeShippingStrikethroughMessageBuilder.strikethroughShippingCostForFreeShippingMessage(
            shippingCost = preDiscountShippingEstimate,
            displayCurrency = displayCurrency,
        )
    }

    private fun buildInsiderFreeShippingLineItem(
        brandToken: String? = null,
        shippingMoney: FaireMoney? = null,
    ): OrderSummaryLineItem {
        val name = resolveBasedOnCombinedDtfsUxExperiment(
            controlKey = "checkout.shipping_with_insider",
            treatmentKey = "checkout.insider_shipping",
        )
        val value = if (shippingMoney != null && shippingMoney.amountCents!! > 0L) {
            stringTranslator.get(
                key = "checkout_line_items.strikethrough_estimated_shipping_cost_free",
                moneyFormatter.format(shippingMoney),
            )
        } else {
            stringTranslator.get("checkout_line_items.free")
        }

        return OrderSummaryLineItem(
            name = name,
            value_ = value,
            style = LineItemStyle.INSIDER_BENEFIT,
            brandToken = brandToken,
        )
    }

    private fun resolveBasedOnCombinedDtfsUxExperiment(controlKey: String, treatmentKey: String): String {
        val key = if (combinedDtfsUxResolver.isEnabled()) treatmentKey else controlKey
        return stringTranslator.get(key)
    }

    private fun buildDiscounts(
        calculatedOrder: CalculatedOrder,
        retailerToken: String?,
        calculatedBrandOrdersGroups: List<CalculatedBrandOrdersGroup>,
        retailerCurrency: CurrencyUnit,
        displayCurrency: CurrencyUnit,
        brandLevel: Boolean,
        hasFreeShippingFirstOrderIncentive: Boolean = false,
    ): List<OrderSummaryLineItem> {
        val discountLineItems = mutableListOf<OrderSummaryLineItem>()
        val calculatedBrandOrders = calculatedBrandOrdersGroups.flatMap { it.brandOrders }

        val evaluatedDiscounts = calculatedBrandOrders.evaluateAndMergeDiscounts()
        val isInFOIForFDContext = retailerToken?.let { token ->
            faireDirectRetailerWithFoiChecker.isFaireDirectRetailerWithFOI(token.toToken())
        } ?: false
        val generalDiscountTypes = BrandLevelDiscountCalculator.generalLevelDiscountTypes() +
            listOfNotNull(BrandDiscount.Type.ELEVATE_SIGNUP.takeIf { isInFOIForFDContext })
        val totalDiscountPercent = evaluatedDiscounts
            .filter { it.type !in generalDiscountTypes && it.isPercentBased() }
            .sumOf { it.brandDiscount.amountBps!! }
            .bpsToPercentage()

        for (brandDiscount in evaluatedDiscounts) {
            val showOnBrandLevel = brandDiscount.type !in generalDiscountTypes
            if (brandLevel != showOnBrandLevel) {
                continue
            }

            val discountAmountCents = brandDiscount.retailerAmount.amountCents
            if (discountAmountCents != null && discountAmountCents != 0L) {
                val discountAmount = moneyChanger.convert(brandDiscount.retailerAmount, displayCurrency)
                val shouldShowFdBrandToken = isInFOIForFDContext && brandDiscount.type == BrandDiscount.Type.ELEVATE_SIGNUP

                discountLineItems.add(
                    OrderSummaryLineItem(
                        name = getBrandDiscountName(brandDiscount.brandDiscount),
                        brandToken = discountBrandToken(calculatedBrandOrdersGroups, brandLevel || shouldShowFdBrandToken),
                        value_ = "- ${moneyFormatter.format(discountAmount)}",
                        valueMoney = -discountAmount,
                        style = discountStyle(brandDiscount.brandDiscount),
                        tooltipText = discountToolTipText(
                            calculatedBrandOrders = calculatedBrandOrders,
                            discount = brandDiscount.brandDiscount,
                            totalDiscountPercent = totalDiscountPercent,
                        ),
                        icon = getBrandDiscountIcon(brandDiscount.brandDiscount),
                    ),
                )
            }
        }

        // Handle custom discount line items.
        if (brandLevel) {
            // Custom Free Shipping promo line item
            val calculatedBrandOrdersGroup = calculatedBrandOrdersGroups.single()
            val applicableFreeShippingBrandPromo = calculatedBrandOrdersGroup.getFreeShippingBrandPromo()
            val hasGuaranteedFreeShipping = calculatedBrandOrdersGroup.hasGuaranteedFreeShipping()
            if (applicableFreeShippingBrandPromo != null && !hasGuaranteedFreeShipping) {
                val label = if (applicableFreeShippingBrandPromo.code!!.isNotEmpty()) {
                    applicableFreeShippingBrandPromo.code
                } else {
                    stringTranslator.get("checkout_line_items.promo")
                }

                discountLineItems.add(
                    OrderSummaryLineItem(
                        name = label,
                        brandToken = calculatedBrandOrdersGroup.brandToken.id,
                        value_ = when {
                            hasFreeShippingFirstOrderIncentive -> {
                                strikethroughShippingCostForFreeShippingMessage(
                                    calculatedOrder = calculatedOrder,
                                    moneyChanger = moneyChanger,
                                    displayCurrency = displayCurrency,
                                )
                            }
                            applicableFreeShippingBrandPromo.discountAsapOnly() ->
                                stringTranslator.get("checkout_line_items.free_asap_shipping_allcaps")
                            else -> stringTranslator.get("checkout_line_items.free_shipping")
                        },
                        valueMoney = null,
                        style = when {
                            hasFreeShippingFirstOrderIncentive -> LineItemStyle.FAIRE_PROMO
                            nextOrActivePromotionalEventFetcher.getNextOrActive().promotionalEvent?.isShowtimeForRetailer == true ->
                                LineItemStyle.FAIRE_PROMOTIONAL_EVENT_PROMO
                            else -> LineItemStyle.BRAND_PROMO
                        },
                    ),
                )
            }
        } else {
            // TODO(ydeng): Remove this as part of cleanup for discount percentage refactor
            // Account for unnamed discounts on the general level
            val unnamedDiscount = calculatedBrandOrdersGroups.unnamedDiscount(retailerCurrency)
            if (unnamedDiscount.amountCents!! > 0L) {
                val valueMoney = moneyChanger.convert(unnamedDiscount, displayCurrency)
                discountLineItems.add(
                    OrderSummaryLineItem(
                        name = stringTranslator.get("checkout_line_items.discount"),
                        value_ = "- ${moneyFormatter.format(valueMoney)}",
                        valueMoney = -valueMoney,
                        style = LineItemStyle.BRAND_PROMO,
                    ),
                )
            }

            // Account for the used Faire credits
            val applicableFaireCredit = calculatedBrandOrdersGroups.retailerBalance(retailerCurrency)
            if (applicableFaireCredit.amountCents!! > 0) {
                val valueMoney = moneyChanger.convert(applicableFaireCredit, displayCurrency)
                discountLineItems.add(
                    OrderSummaryLineItem(
                        name = stringTranslator.get("checkout_line_items.faire_credit"),
                        value_ = "- ${moneyFormatter.format(valueMoney)}",
                        valueMoney = -valueMoney,
                        style = LineItemStyle.FAIRE_CREDIT,
                    ),
                )
            }
        }

        return discountLineItems
    }

    private fun getBrandDiscountName(brandDiscount: BrandDiscount): String {
        val isFDRetailerWithFOI = brandDiscount.retailerToken?.let {
            faireDirectRetailerWithFoiChecker.isFaireDirectRetailerWithFOI(it.toToken())
        } ?: false
        val updatedBrandDiscount = brandDiscount.copy(isFDRetailerWithFOI = isFDRetailerWithFOI)
        return brandDiscountNameProvider.brandDiscountName(updatedBrandDiscount)
    }

    private fun discountBrandToken(
        calculatedBrandOrdersGroups: List<CalculatedBrandOrdersGroup>,
        shouldShowBrandToken: Boolean,
    ): String? {
        return if (shouldShowBrandToken) {
            calculatedBrandOrdersGroups.first().brandToken.id
        } else {
            null
        }
    }

    private fun discountToolTipText(
        calculatedBrandOrders: List<CalculatedBrandOrder>,
        discount: BrandDiscount,
        totalDiscountPercent: Double,
    ): String? {
        val discountBenefit = discount.appliedOffer?.discountBenefit
        val recurring = discount.appliedOffer?.recurring
        val maxOfferAmount = if (discountBenefit?.discountBpsCapAmount != null) {
            moneyFormatter.format(
                money = discountBenefit.discountBpsCapAmount!!,
                showCents = ShowCents.NONZERO,
            )
        } else {
            null
        }

        if (discount.type in FIRST_ORDER_INCENTIVE_PERCENTAGE_DISCOUNTS &&
            discountBenefit != null &&
            discountBenefit.discountBpsCapAmount != null &&
            discountBenefit.discountBps != null
        ) {
            // bps discount is always in cents format
            val percentDiscount = discountBenefit.discountBps!!.div(100L)
            return stringTranslator.get(
                "checkout_line_items.welcome_offer.first_order_incentive_x_percent_off.tooltip",
                percentDiscount,
                maxOfferAmount!!,
            )
        }

        if (discount.type == BrandDiscount.Type.OPENING_ORDER_DISCOUNT && discountBenefit?.discountBps != null) {
            val percentDiscount = discountBenefit.discountBps!!.div(100L)
            return if (discountBenefit.discountBpsCapAmount != null) {
                if (recurring == false) {
                    stringTranslator.get(
                        "checkout_line_items.opening_order_incentive.with_maximum.not_recurring.tooltip",
                        percentDiscount,
                        maxOfferAmount!!,
                    )
                } else {
                    stringTranslator.get(
                        "checkout_line_items.opening_order_incentive.with_maximum.tooltip",
                        percentDiscount,
                        maxOfferAmount!!,
                    )
                }
            } else {
                if (recurring == false) {
                    stringTranslator.get(
                        "checkout_line_items.opening_order_incentive.without_maximum.not_recurring.tooltip",
                        percentDiscount,
                    )
                } else {
                    stringTranslator.get(
                        "checkout_line_items.opening_order_incentive.without_maximum.tooltip",
                        percentDiscount,
                    )
                }
            }
        }

        if (
            (
                discount.type == BrandDiscount.Type.FD_MARKETPLACE_DISCOUNT ||
                    discount.type == BrandDiscount.Type.EVERGREEN_FAIRE_DIRECT_MARKETPLACE_DISCOUNT
                )
            && discountBenefit?.discountBps != null
        ) {
            val percentDiscount = discountBenefit.discountBps!!.div(100L)
            return stringTranslator.get(
                "checkout_line_items.faire_direct_marketplace_discount.tooltip",
                percentDiscount,
                maxOfferAmount!!,
            )
        }

        if (discount.type!! == BrandDiscount.Type.ELEVATE_SIGNUP && discount.amountBps != null) {
            // Only percentage based FD discounts get the tooltip, not the fixed amount ones
            return stringTranslator.get(
                "checkout_line_items.faire_direct_percentage_discount_max_amount.tooltip",
                discount.originalAmountBps!!.div(100L),
                moneyFormatter.format(
                    money = discount.maxPercentageDiscountAmount!!,
                    showCents = ShowCents.NEVER,
                ),
            )
        }

        if (discount.type!! in PromotionalEventType.entries.map { it.discountMatchType }) {
            val appliedBrandPromo = discount.appliedBrandPromo
            val shouldAddPreorderExclusionTooltip = appliedBrandPromo?.promotionalEventType != null
                && appliedBrandPromo.excludesPreordersFromDiscount
                && calculatedBrandOrders.any { it.isPreorder }

            @PropertyKey val key = if (shouldAddPreorderExclusionTooltip) {
                "checkout_line_items.faire_discount_match_excluding_preorder.tooltip"
            } else {
                "checkout_line_items.faire_discount_match.tooltip"
            }
            return stringTranslator.get(key, totalDiscountPercent)
        }

        if (discount.type == BrandDiscount.Type.VOLUME_BASED_DISCOUNT) {
            val cartTotal = calculatedBrandOrders.first { it.brandToken.id == discount.brandToken }.retailerGrossItemsAmount
            val thresholdData = volumeBasedDiscountService.getCartNextThresholdInteraction(
                retailerToken = discount.retailerToken!!.toToken<RETAILER>(),
                brandToken = discount.brandToken!!.toToken<BRAND>(),
                cartTotal = cartTotal,
            )
            if (thresholdData != null && thresholdData.nextDiscountUnlocked) {
                return stringTranslator.get(
                    "volume_pricing.cart.line_item.over_threshold",
                    thresholdData.nextDiscountPercentage,
                )
            }
        }

        if (discount.type == BrandDiscount.Type.BRAND_SPECIFIC_CREDIT) {
            val formattedDate = dateFormatter.format(discount.expiresAt!!.toDateTime(), FaireDateFormat.SHORT_DATE_WITH_YEAR)

            val remainingCreditBalance = discount.appliedBrandSpecificCreditUnusedAmount ?: return null

            return when (discount.appliedBrandSpecificCreditType) {
                BrandSpecificCredit.BrandSpecificCreditType.EXCLUSIVITY -> stringTranslator.get(
                    key = "checkout_line_items.exclusivity_credit.tooltip",
                    discount.brandName!!,
                    moneyFormatter.format(remainingCreditBalance),
                    formattedDate,
                )
                BrandSpecificCredit.BrandSpecificCreditType.VOLUME_PRICING -> stringTranslator.get(
                    key = "checkout_line_items.volume_pricing_credit.tooltip",
                    moneyFormatter.format(remainingCreditBalance),
                    formattedDate,
                )
                BrandSpecificCredit.BrandSpecificCreditType.BRAND_SPECIFIC_CREDIT_TYPE_UNKNOWN, null -> null
            }
        }

        if (discount.type == BrandDiscount.Type.PRODUCT_REVIEWS_INCENTIVE_V1) {
            return stringTranslator.get("product_reviews_incentive.checkout.line_item_tooltip")
        }

        return null
    }

    private fun getBrandDiscountIcon(brandDiscount: BrandDiscount): FaireIcon? {
        val type = when {
            brandDiscount.type == BrandDiscount.Type.VOLUME_BASED_DISCOUNT -> FaireIcon.Type.VOLUME_BASED_DISCOUNT
            else -> null
        }
        return if (type != null) {
            FaireIcon(type = type, color = "#5A1E09")
        } else {
            null
        }
    }

    private fun discountStyle(brandDiscount: BrandDiscount): LineItemStyle {
        return when {
            brandDiscount.appliedBrandPromo?.promotionalEventType.isMarketEvent -> LineItemStyle.FAIRE_PROMOTIONAL_EVENT_PROMO
            brandDiscount.type == BrandDiscount.Type.BRAND_PROMO || MATCHED_DISCOUNT_TYPES.contains(brandDiscount.type) ->
                LineItemStyle.BRAND_PROMO

            brandDiscount.type in FASHION_WEEK_DISCOUNTS -> LineItemStyle.FAIRE_FASHION_WEEK_DISCOUNT
            brandDiscount.type == BrandDiscount.Type.R2M_REFERRAL -> LineItemStyle.R2M_CREDIT
            brandDiscount.type == BrandDiscount.Type.ELEVATE_SIGNUP -> LineItemStyle.ELEVATE_CREDIT
            brandDiscount.type == BrandDiscount.Type.INSIDER_LOCAL_DISCOUNT -> LineItemStyle.INSIDER_BENEFIT
            brandDiscount.type == BrandDiscount.Type.INSIDER_OPENING_ORDER_DISCOUNT -> LineItemStyle.INSIDER_BENEFIT
            brandDiscount.type in BrandLevelDiscountCalculator.generalLevelDiscountTypes() -> LineItemStyle.FAIRE_PROMO
            brandDiscount.type == BrandDiscount.Type.VOLUME_BASED_DISCOUNT -> LineItemStyle.VOLUME_BASED_DISCOUNT
            else -> LineItemStyle.BRAND_PROMO
        }
    }

    private fun isMultiBrand(brandOrdersGroupSize: Int): Boolean {
        return brandOrdersGroupSize > 1
    }

    private fun getFreeShippingThresholdCheckoutTooltip(
        calculatedOrder: CalculatedOrder,
    ): String? {
        return if (calculatedOrder.isGuaranteedFreeShippingThreshold()) {
            stringTranslator.get("checkout_line_items.shipping_cost_checkout_guaranteed_free_shipping_threshold")
        } else {
            null
        }
    }

    private fun isOverBrandMinimum(
        calculatedOrder: CalculatedOrder,
        minimumAmountByBrandToken: Map<Token<BRAND>, FaireMoney>,
    ): Boolean {
        val brandOrderGroups = calculatedOrder.brandOrdersGroups.values
        if (brandOrderGroups.isEmpty()) return false
        val brandOrder = brandOrderGroups.first()
        val brandMinimum = minimumAmountByBrandToken.getValue(brandOrder.brandToken)
        val currency = brandOrder.retailerGrossItemsAmount().currencyUnit()
        val itemTotal = brandOrderGroups.sumByFaireMoney(currency) { it.retailerGrossItemsAmount() }
        return itemTotal >= moneyChanger.convert(brandMinimum, currency)
    }

    private fun isOverBrandMinimum(
        calculatedBrandOrdersGroup: CalculatedBrandOrdersGroup,
        brandMinimum: FaireMoney,
    ): Boolean {
        val itemTotal = calculatedBrandOrdersGroup.retailerGrossItemsAmount()
        return itemTotal >= moneyChanger.convert(brandMinimum, itemTotal.currencyUnit())
    }
}

private fun CalculatedBrandOrdersGroup.getFreeShippingBrandPromo(): BrandPromo? {
    // INTERNATIONAL_WELCOME_FREE_SHIPPING and Insider gets precedence over brand promo free shipping
    if (brandOrders.any { it.freeShippingReason == INTERNATIONAL_WELCOME_FREE_SHIPPING } || hasInsiderFreeShipping()) {
        return null
    }
    val brandPromosWithFreeShipping = appliedBrandPromos.filter { it.freeShipping == true }
    check(brandPromosWithFreeShipping.size <= 1) {
        "Only one brand promo should be applied with free shipping"
    }
    val brandPromoWithFreeShipping = brandPromosWithFreeShipping.singleOrNull()
    return if (brandPromoWithFreeShipping?.shipAvailability == ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED) {
        if (brandOrders.all { it.isPreorder }) null else brandPromoWithFreeShipping
    } else {
        brandPromoWithFreeShipping
    }
}

private fun CalculatedOrder.everyBrandHasFreeShippingBrandPromo(): Boolean {
    val brandOrdersGroups = brandOrdersGroups.values
    return brandOrdersGroups.isNotEmpty()
        && brandOrdersGroups.all { brandOrdersGroup ->
            !brandOrdersGroup.hasInsiderFreeShipping()
                && !brandOrdersGroup.hasGuaranteedFreeShipping()
                && brandOrdersGroup.appliedBrandPromos.any { (it.freeShipping ?: false) && !it.discountAsapOnly() }
        }
}

private fun CalculatedOrder.hasInternationalFreeShipping(): Boolean {
    return brandOrdersGroups.values
        .flatMap { it.brandOrders }
        .mapToSet { it.freeShippingReason }
        .singleOrNull() == INTERNATIONAL_WELCOME_FREE_SHIPPING
}

private fun CalculatedOrder.hasFirstOrderFreeShipping(): Boolean {
    return brandOrdersGroups.values
        .flatMap { it.brandOrders }
        .mapToSet { it.freeShippingReason }
        .firstOrNull() == FreeShippingReason.FIRST_ORDER_FREE_SHIPPING
}

private fun CalculatedOrder.getEvaluatedOrderLevelDiscounts(): Sequence<EvaluatedBrandDiscount> {
    return brandOrdersGroups.values
        .asSequence()
        .flatMap { it.brandOrders }
        .flatMap { it.evaluatedOrderLevelDiscounts }
}

fun CalculatedOrder.hasFirstOrderIncentive(): Boolean {
    return getEvaluatedOrderLevelDiscounts().any { it.type in FIRST_ORDER_INCENTIVE_DISCOUNTS }
}

fun CalculatedOrder.hasFreeShippingFirstOrderIncentive(): Boolean {
    return getEvaluatedOrderLevelDiscounts().any { it.type in FIRST_ORDER_INCENTIVE_DISCOUNTS && it.freeShipping }
}

fun CalculatedOrder.onlyHasFaireDirectDiscountBrands(): Boolean {
    val brandTokens = brandOrdersGroups.keys
    val faireDirectDiscountBrands = getEvaluatedOrderLevelDiscounts()
        .mapNotNullToSet { discount ->
            if (discount.type == BrandDiscount.Type.ELEVATE_SIGNUP) {
                discount.brandDiscount.brandToken?.toToken<BRAND>()
            } else {
                null
            }
        }

    return brandTokens == faireDirectDiscountBrands
}

fun CalculatedOrder.getFaireDirectDiscountBrandToken(): String? {
    return getEvaluatedOrderLevelDiscounts()
        .singleOrNull { it.type == BrandDiscount.Type.ELEVATE_SIGNUP }
        ?.brandDiscount?.brandToken
}
