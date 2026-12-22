package com.faire.carts.v2

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.carts.CoreCartSetting.UPDATE_ORDER_SUMMARY_BRAND_LINE_ITEM_NAME_WITH_MARGIN_010626
import com.faire.carts.migrating.FreeShippingStrikethroughMessageBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SPECIFIC_CREDIT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat.SHORT_DATE_WITH_YEAR
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.orders.BrandDiscountNameProvider
import com.faire.orders.CalculatedBrandOrder
import com.faire.orders.CalculatedBrandOrdersGroup
import com.faire.orders.CalculatedOrder
import com.faire.orders.CalculatedShipmentItem
import com.faire.orders.EvaluatedBrandDiscount
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.common.PromotionalEventType.FAIRE_MARKET_JULY_2026
import com.faire.proto.data.BrandDiscount
import com.faire.proto.data.BrandOrder.FreeDutiesReason
import com.faire.proto.data.BrandOrder.FreeDutiesReason.FREE_DUTIES_PROMO_2021
import com.faire.proto.data.BrandOrder.FreeDutiesReason.INSIDER_FREE_DUTIES
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED
import com.faire.proto.data.BrandSpecificCredit.BrandSpecificCreditType
import com.faire.proto.data.BrandSpecificCredit.BrandSpecificCreditType.EXCLUSIVITY
import com.faire.proto.data.BrandSpecificCredit.BrandSpecificCreditType.VOLUME_PRICING
import com.faire.proto.data.CurrencyConversionRate
import com.faire.proto.data.EstimatedShippingCostSource.MODEL_GENERATED
import com.faire.proto.data.EstimatedShippingCostSource.UPM_FAIRE_FUNDED_FLAT_RATE_SHIPPING
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason.INSIDER_FREE_SHIPPING_THRESHOLD_WAIVED
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_BY_RELATIONSHIP
import com.faire.proto.data.LineItemStyle
import com.faire.proto.data.OrderSummaryLineItem
import com.faire.proto.data.OrderSummaryLineItem.LineItemPlacement.EXCLUDED_FROM_TOTAL
import com.faire.proto.data.Retailer
import com.faire.proto.data.ShippingCostEstimate
import com.faire.proto.data.ShippingMethod.ShippingMethodType.INSIDER_UPSELL_V2
import com.faire.proto.data.TaxDetail
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.retailers.signup_incentive_overlap.FaireDirectRetailerWithFoiChecker
import com.faire.settings.Settings
import com.faire.shipments.faireFundedGuaranteedShipping.FakeFaireFundedGuaranteedShippingEligibilityChecker
import com.faire.shipments.guaranteed_dtf.RetailerUpfrontDtfEligibilityChecker
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val FREE_DUTIES_LINE_ITEM_NAMES =
    setOf("checkout.duties_with_insider", "checkout.insider_duties", "invoices.import_duties")

private const val BRAND_PROMO_LINE_NAME = "BRAND (15% Off)"
private const val MARKET_MATCH_LINE_NAME = "Faire's Market match (10% Off)"
private const val MARKET_MATCH_TOOLTIP_KEY = "checkout_line_items.faire_discount_match.tooltip"
private const val MARKET_MATCH_EXCLUDING_PREORDER_TOOLTIP_KEY =
    "checkout_line_items.faire_discount_match_excluding_preorder.tooltip"
private val MARKET_MATCH_DISCOUNT_TYPE = BrandDiscount.Type.FAIRE_MARKET_JULY_2026
private val CREDIT_EXPIRES_AT = DateTime(2027, 1, 1, 0, 0, DateTimeZone.UTC)

@TagProductArea(ProductArea.CHECKOUT)
internal class CheckoutLineItemsBuilderV2Test {
    private val settings = mockk<Settings>(relaxed = true)
    private val moneyChanger = mockk<MoneyChanger>()
    private val dateFormatter = mockk<DateFormatter>(relaxed = true)
    private val moneyFormatter = mockk<MoneyFormatter>()
    private val stringTranslator = mockk<StringTranslator>()
    private val nextOrActivePromotionalEventFetcher = mockk<NextOrActivePromotionalEventFetcher>(relaxed = true)
    private val brandDiscountNameProvider = mockk<BrandDiscountNameProvider>(relaxed = true)
    private val faireDirectRetailerWithFoiChecker = mockk<FaireDirectRetailerWithFoiChecker>(relaxed = true)
    private val volumeBasedDiscountService = mockk<CoreVolumeBasedDiscountService>(relaxed = true)
    private val checkoutLineItemsDutiesTaxesFeesService = mockk<CheckoutLineItemsDutiesTaxesFeesService>(relaxed = true)

    private val freeShippingStrikethroughMessageBuilder = mockk<FreeShippingStrikethroughMessageBuilder>(relaxed = true)
    private val combinedDtfsUxResolver = mockk<CombinedDtfsUxResolver>(relaxed = true)
    private val retailerUpfrontDtfEligibilityChecker = mockk<RetailerUpfrontDtfEligibilityChecker>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val faireFundedGuaranteedShippingEligibilityChecker = FakeFaireFundedGuaranteedShippingEligibilityChecker()
        .apply {
            isEligible = false
            onGuaranteed = false
            onFlatRate = false
        }

    private val builder = CheckoutLineItemsBuilderV2(
        settings = settings,
        moneyChanger = moneyChanger,
        dateFormatter = dateFormatter,
        moneyFormatter = moneyFormatter,
        stringTranslator = stringTranslator,
        nextOrActivePromotionalEventFetcher = nextOrActivePromotionalEventFetcher,
        brandDiscountNameProvider = brandDiscountNameProvider,
        faireDirectRetailerWithFoiChecker = faireDirectRetailerWithFoiChecker,
        volumeBasedDiscountService = volumeBasedDiscountService,
        checkoutLineItemsDutiesTaxesFeesService = checkoutLineItemsDutiesTaxesFeesService,
        freeShippingStrikethroughMessageBuilder = freeShippingStrikethroughMessageBuilder,
        combinedDtfsUxResolver = combinedDtfsUxResolver,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        faireFundedGuaranteedShippingEligibilityChecker = faireFundedGuaranteedShippingEligibilityChecker,
        retailerUpfrontDtfEligibilityChecker = retailerUpfrontDtfEligibilityChecker,
        shipmentSubtotalLineItemsBuilder = ShipmentSubtotalLineItemsBuilder(
            stringTranslator = stringTranslator,
            moneyChanger = moneyChanger,
            moneyFormatter = moneyFormatter,
        ),
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val retailer = Retailer(token = retailerToken.id, currency = CurrencyUnit.USD.code)

    @BeforeEach
    fun setUp() {
        every { settings.get(UPDATE_ORDER_SUMMARY_BRAND_LINE_ITEM_NAME_WITH_MARGIN_010626) } returns false
        every { moneyChanger.convert(any<FaireMoney>(), CurrencyUnit.USD) } answers { firstArg() }
        every { moneyFormatter.format(any<FaireMoney>()) } returns "$0.00"
        every { moneyFormatter.format(moneyOf(15_00L, CurrencyUnit.USD)) } returns "$15.00"
        every { moneyFormatter.format(moneyOf(10_00L, CurrencyUnit.USD)) } returns "$10.00"
        every { stringTranslator.get(any<String>()) } answers { firstArg() }
        every { stringTranslator.get(any<String>(), *anyVararg()) } answers {
            val key = firstArg<String>()
            val args = secondArg<Array<*>>()
            if (args.isEmpty()) key else "$key|${args.joinToString()}"
        }
        every { combinedDtfsUxResolver.isEnabled() } returns false
        every {
            brandDiscountNameProvider.brandDiscountName(match { it.type == BrandDiscount.Type.BRAND_PROMO })
        } returns BRAND_PROMO_LINE_NAME
        every {
            brandDiscountNameProvider.brandDiscountName(match { it.type == MARKET_MATCH_DISCOUNT_TYPE })
        } returns MARKET_MATCH_LINE_NAME
    }

    @Test
    fun `buildBrandLineItems suppresses Insider shipping row for flat-rate Faire funded guaranteed shipping`() {
        val calculatedOrder = calculatedOrder(
            freeShippingReason = INSIDER_MEMBERSHIP3_BY_RELATIONSHIP,
            shippingCost = moneyOf(10_00L, CurrencyUnit.USD),
        )

        val lineItems = builder.buildBrandLineItems(
            calculatedOrder = calculatedOrder,
            displayCurrency = CurrencyUnit.USD,
            retailer = retailer,
            hasFreeShippingFirstOrderIncentive = false,
            isBrandCartSummary = true,
            minimumAmountByBrandToken = mapOf(brandToken to moneyOf(0L, CurrencyUnit.USD)),
        )

        assertThat(lineItems).noneMatch { it.style == LineItemStyle.INSIDER_BENEFIT }
    }

    @Test
    fun `buildBrandLineItems omits brand-level Insider shipping row for single-brand Insider upsell checkout`() {
        val calculatedOrder = insiderCalculatedOrder(brandCount = 1)

        val lineItems = builder.buildBrandLineItems(
            calculatedOrder = calculatedOrder,
            displayCurrency = CurrencyUnit.USD,
            retailer = retailer,
            shippingMethodType = INSIDER_UPSELL_V2,
            hasFreeShippingFirstOrderIncentive = false,
            isBrandCartSummary = false,
            minimumAmountByBrandToken = calculatedOrder.zeroBrandMinimums(),
        )

        assertThat(lineItems).noneMatch { it.style == LineItemStyle.INSIDER_BENEFIT }
    }

    @Test
    fun `buildBrandLineItems uses short estimated shipping copy for residual brand shipping in mixed Insider carts`() {
        val insiderBrandToken = Token.generate<BRAND>()
        val paidShippingBrandToken = Token.generate<BRAND>()
        val shippingCost = moneyOf(10_00L, CurrencyUnit.USD)
        val calculatedOrder = CalculatedOrder(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            brandOrdersGroups = mapOf(
                insiderBrandToken to brandOrdersGroup(
                    brandToken = insiderBrandToken,
                    freeShippingReason = INSIDER_MEMBERSHIP3_BY_RELATIONSHIP,
                    shippingCost = moneyOf(0L, CurrencyUnit.USD),
                ),
                paidShippingBrandToken to brandOrdersGroup(
                    brandToken = paidShippingBrandToken,
                    freeShippingReason = null,
                    shippingCost = shippingCost,
                ),
            ),
        )

        val lineItems = builder.buildBrandLineItems(
            calculatedOrder = calculatedOrder,
            displayCurrency = CurrencyUnit.USD,
            retailer = retailer,
            shippingMethodType = INSIDER_UPSELL_V2,
            hasFreeShippingFirstOrderIncentive = false,
            isBrandCartSummary = false,
            minimumAmountByBrandToken = calculatedOrder.zeroBrandMinimums(),
        )

        val residualShippingLine = lineItems.single { it.style == LineItemStyle.SHIPPING_ESTIMATE }
        with(residualShippingLine) {
            assertThat(name).isEqualTo("checkout_line_items.estimated_shipping_cost.short")
            assertThat(brandToken).isEqualTo(paidShippingBrandToken.id)
            assertThat(valueMoney).isEqualTo(shippingCost)
        }
    }

    @Test
    fun `buildBrandLineItems keeps brand-level Insider shipping rows for multi-brand Insider upsell checkout`() {
        val calculatedOrder = insiderCalculatedOrder(brandCount = 2)

        val lineItems = builder.buildBrandLineItems(
            calculatedOrder = calculatedOrder,
            displayCurrency = CurrencyUnit.USD,
            retailer = retailer,
            shippingMethodType = INSIDER_UPSELL_V2,
            hasFreeShippingFirstOrderIncentive = false,
            isBrandCartSummary = false,
            minimumAmountByBrandToken = calculatedOrder.zeroBrandMinimums(),
        )

        assertThat(lineItems.count { it.style == LineItemStyle.INSIDER_BENEFIT }).isEqualTo(2)
    }

    @Test
    fun `buildBrandLineItems keeps brand-level Insider shipping row for single-brand brand cart summary`() {
        val calculatedOrder = insiderCalculatedOrder(brandCount = 1)

        val lineItems = builder.buildBrandLineItems(
            calculatedOrder = calculatedOrder,
            displayCurrency = CurrencyUnit.USD,
            retailer = retailer,
            shippingMethodType = INSIDER_UPSELL_V2,
            hasFreeShippingFirstOrderIncentive = false,
            isBrandCartSummary = true,
            minimumAmountByBrandToken = calculatedOrder.zeroBrandMinimums(),
        )

        assertThat(lineItems.count { it.style == LineItemStyle.INSIDER_BENEFIT }).isEqualTo(1)
    }

    @Test
    fun `buildGeneralLineItems shows a free Insider shipping row when the first order threshold is waived`() {
        val calculatedOrder = multiBrandCalculatedOrder(
            brandTokens = listOf(brandToken),
            freeShippingReason = INSIDER_FREE_SHIPPING_THRESHOLD_WAIVED,
        )

        val lineItems = builder.buildGeneralLineItems(
            retailer = retailer,
            displayCurrency = CurrencyUnit.USD,
            calculatedOrder = calculatedOrder,
            addSubTotalLineItem = false,
            hasFreeShippingFirstOrderIncentive = false,
            isBrandCartSummary = false,
            isCartPage = false,
            minimumAmountByBrandToken = calculatedOrder.zeroBrandMinimums(),
            totalBrokerageFees = moneyOf(0L, CurrencyUnit.USD),
            destinationCountry = null,
            isDutiesTaxesFeesLoading = false,
            isFaireSourceCart = false,
        )

        with(lineItems.single { it.style == LineItemStyle.INSIDER_BENEFIT }) {
            assertThat(name).isEqualTo("checkout.shipping_with_insider")
            assertThat(value_).isEqualTo("checkout_line_items.free")
        }
    }

    @Test
    fun `buildBrandLineItems uses existing Insider benefit copy for control`() {
        every { combinedDtfsUxResolver.isEnabled() } returns false

        val insiderBenefitNames = buildInsiderBenefitNames()

        assertThat(insiderBenefitNames).containsExactly(
            "checkout.shipping_with_insider",
            "checkout.duties_with_insider",
        )
    }

    @Test
    fun `buildBrandLineItems uses sentence case Insider benefit copy for treatment`() {
        every { combinedDtfsUxResolver.isEnabled() } returns true

        val insiderBenefitNames = buildInsiderBenefitNames()

        assertThat(insiderBenefitNames).containsExactly(
            "checkout.insider_shipping",
            "checkout.insider_duties",
        )
    }

    @Test
    fun `buildBrandLineItems sets lineItemPlacement to EXCLUDED_FROM_TOTAL for the Insider free duties row when combined DTFs UX is enabled`() {
        every { combinedDtfsUxResolver.isEnabled() } returns true

        val calculatedOrder = calculatedOrder(
            freeShippingReason = null,
            shippingCost = moneyOf(10_00L, CurrencyUnit.USD),
            freeDutiesReason = INSIDER_FREE_DUTIES,
        )

        val freeDutiesLineItem = buildBrandFreeDutiesLineItem(
            calculatedOrder = calculatedOrder,
            hasFreeShippingFirstOrderIncentive = false,
        )

        with(freeDutiesLineItem) {
            assertThat(name).isEqualTo("checkout.insider_duties")
            assertThat(value_).isEqualTo("invoices.free")
            assertThat(valueMoney).isNull()
            assertThat(style).isEqualTo(LineItemStyle.INSIDER_BENEFIT)
            assertThat(lineItemPlacement).isEqualTo(EXCLUDED_FROM_TOTAL)
            assertThat(brandToken).isEqualTo(this@CheckoutLineItemsBuilderV2Test.brandToken.id)
        }
    }

    @Test
    fun `buildBrandLineItems adds a zero import duties row for a DDP covered brand`() {
        val calculatedOrder = calculatedOrder(
            freeShippingReason = null,
            shippingCost = moneyOf(10_00L, CurrencyUnit.USD),
        )

        val ddpDutiesLineItem = buildBrandDdpDutiesLineItem(
            calculatedOrder = calculatedOrder,
            ddpCoveredDutiesBrandTokens = setOf(brandToken),
        )

        with(ddpDutiesLineItem) {
            assertThat(name).isEqualTo("invoices.import_duties")
            assertThat(value_).isEqualTo("$0.00")
            assertThat(valueMoney).isEqualTo(moneyOf(0L, CurrencyUnit.USD))
            assertThat(style).isEqualTo(LineItemStyle.BRAND_PROMO)
            assertThat(tooltipText).isEqualTo("checkout_line_items.ddp_import_duties.tooltip")
            assertThat(brandToken).isEqualTo(this@CheckoutLineItemsBuilderV2Test.brandToken.id)
            assertThat(isLoading).isNull()
            assertThat(lineItemPlacement).isNull()
        }
    }

    @Test
    fun `buildBrandLineItems sets lineItemPlacement to EXCLUDED_FROM_TOTAL for the DDP duties row when combined DTFs UX is enabled`() {
        every { combinedDtfsUxResolver.isEnabled() } returns true

        val calculatedOrder = calculatedOrder(
            freeShippingReason = null,
            shippingCost = moneyOf(10_00L, CurrencyUnit.USD),
        )

        val ddpDutiesLineItem = buildBrandDdpDutiesLineItem(
            calculatedOrder = calculatedOrder,
            ddpCoveredDutiesBrandTokens = setOf(brandToken),
        )

        assertThat(ddpDutiesLineItem.lineItemPlacement).isEqualTo(EXCLUDED_FROM_TOTAL)
    }

    @Test
    fun `buildBrandLineItems prefers the DDP duties row over the free duties row`() {
        val calculatedOrder = calculatedOrder(
            freeShippingReason = null,
            shippingCost = moneyOf(10_00L, CurrencyUnit.USD),
            freeDutiesReason = INSIDER_FREE_DUTIES,
        )

        val dutiesLineItems = buildBrandLineItemsWithDdp(
            calculatedOrder = calculatedOrder,
            ddpCoveredDutiesBrandTokens = setOf(brandToken),
        ).filter { it.name in FREE_DUTIES_LINE_ITEM_NAMES }

        assertThat(dutiesLineItems).hasSize(1)
        with(dutiesLineItems.single()) {
            assertThat(name).isEqualTo("invoices.import_duties")
            assertThat(valueMoney).isEqualTo(moneyOf(0L, CurrencyUnit.USD))
            assertThat(style).isEqualTo(LineItemStyle.BRAND_PROMO)
        }
    }

    @Test
    fun `buildBrandLineItems adds the DDP duties row only for the DDP covered brand in a mixed cart`() {
        val ddpBrandToken = Token.generate<BRAND>()
        val nonDdpBrandToken = Token.generate<BRAND>()
        val calculatedOrder = multiBrandCalculatedOrder(listOf(ddpBrandToken, nonDdpBrandToken))

        val dutiesLineItems = builder.buildBrandLineItems(
            calculatedOrder = calculatedOrder,
            displayCurrency = CurrencyUnit.USD,
            retailer = retailer,
            hasFreeShippingFirstOrderIncentive = false,
            isBrandCartSummary = false,
            minimumAmountByBrandToken = calculatedOrder.zeroBrandMinimums(),
            ddpCoveredDutiesBrandTokens = setOf(ddpBrandToken),
        ).filter { it.name in FREE_DUTIES_LINE_ITEM_NAMES }

        assertThat(dutiesLineItems).hasSize(1)
        assertThat(dutiesLineItems.single().brandToken).isEqualTo(ddpBrandToken.id)
    }

    @Test
    fun `buildBrandLineItems sets lineItemPlacement to EXCLUDED_FROM_TOTAL for the promo free duties row when combined DTFs UX is enabled`() {
        every { combinedDtfsUxResolver.isEnabled() } returns true

        val calculatedOrder = calculatedOrder(
            freeShippingReason = null,
            shippingCost = moneyOf(10_00L, CurrencyUnit.USD),
            freeDutiesReason = FREE_DUTIES_PROMO_2021,
        )

        val freeDutiesLineItem = buildBrandFreeDutiesLineItem(
            calculatedOrder = calculatedOrder,
            hasFreeShippingFirstOrderIncentive = false,
        )

        with(freeDutiesLineItem) {
            assertThat(name).isEqualTo("invoices.import_duties")
            assertThat(value_).isEqualTo("invoices.free")
            assertThat(valueMoney).isNull()
            assertThat(style).isEqualTo(LineItemStyle.BRAND_PROMO)
            assertThat(lineItemPlacement).isEqualTo(EXCLUDED_FROM_TOTAL)
        }
    }

    @Test
    fun `buildBrandLineItems sets lineItemPlacement to EXCLUDED_FROM_TOTAL for the Insider free duties row on a first order incentive when combined DTFs UX is enabled`() {
        every { combinedDtfsUxResolver.isEnabled() } returns true

        val calculatedOrder = calculatedOrder(
            freeShippingReason = null,
            shippingCost = moneyOf(10_00L, CurrencyUnit.USD),
            freeDutiesReason = INSIDER_FREE_DUTIES,
        )

        val freeDutiesLineItem = buildBrandFreeDutiesLineItem(
            calculatedOrder = calculatedOrder,
            hasFreeShippingFirstOrderIncentive = true,
        )

        with(freeDutiesLineItem) {
            assertThat(name).isEqualTo("invoices.import_duties")
            assertThat(style).isEqualTo(LineItemStyle.BRAND_PROMO)
            assertThat(lineItemPlacement).isEqualTo(EXCLUDED_FROM_TOTAL)
        }
    }

    @Test
    fun `buildBrandLineItems omits lineItemPlacement for free duties rows when combined DTFs UX is disabled`() {
        every { combinedDtfsUxResolver.isEnabled() } returns false

        val insiderFreeDutiesLineItem = buildBrandFreeDutiesLineItem(
            calculatedOrder = calculatedOrder(
                freeShippingReason = null,
                shippingCost = moneyOf(10_00L, CurrencyUnit.USD),
                freeDutiesReason = INSIDER_FREE_DUTIES,
            ),
            hasFreeShippingFirstOrderIncentive = false,
        )
        val promoFreeDutiesLineItem = buildBrandFreeDutiesLineItem(
            calculatedOrder = calculatedOrder(
                freeShippingReason = null,
                shippingCost = moneyOf(10_00L, CurrencyUnit.USD),
                freeDutiesReason = FREE_DUTIES_PROMO_2021,
            ),
            hasFreeShippingFirstOrderIncentive = false,
        )

        assertThat(insiderFreeDutiesLineItem.lineItemPlacement).isNull()
        assertThat(promoFreeDutiesLineItem.lineItemPlacement).isNull()
    }

    @Test
    fun `buildBrandLineItems omits the free duties row when the brand order has no free duties reason`() {
        val calculatedOrder = calculatedOrder(
            freeShippingReason = null,
            shippingCost = moneyOf(10_00L, CurrencyUnit.USD),
        )

        val lineItems = builder.buildBrandLineItems(
            calculatedOrder = calculatedOrder,
            displayCurrency = CurrencyUnit.USD,
            retailer = retailer,
            hasFreeShippingFirstOrderIncentive = false,
            isBrandCartSummary = true,
            minimumAmountByBrandToken = mapOf(brandToken to moneyOf(0L, CurrencyUnit.USD)),
        )

        assertThat(lineItems).noneMatch { it.name in FREE_DUTIES_LINE_ITEM_NAMES }
    }

    @Test
    fun `buildBrandLineItems styles a market event brand promo discount as a promotional event promo`() {
        val lineItems = marketPromoBrandLineItems()

        with(lineItems.single { it.name == BRAND_PROMO_LINE_NAME }) {
            assertThat(value_).isEqualTo("- $15.00")
            assertThat(valueMoney).isEqualTo(moneyOf(-15_00L, CurrencyUnit.USD))
            assertThat(style).isEqualTo(LineItemStyle.FAIRE_PROMOTIONAL_EVENT_PROMO)
            assertThat(tooltipText).isNull()
            assertThat(brandToken).isEqualTo(this@CheckoutLineItemsBuilderV2Test.brandToken.id)
        }
    }

    @Test
    fun `buildBrandLineItems adds the Faire market match discount with the combined promotion percentage tooltip`() {
        val lineItems = marketPromoBrandLineItems()

        with(lineItems.single { it.name == MARKET_MATCH_LINE_NAME }) {
            assertThat(value_).isEqualTo("- $10.00")
            assertThat(valueMoney).isEqualTo(moneyOf(-10_00L, CurrencyUnit.USD))
            assertThat(style).isEqualTo(LineItemStyle.FAIRE_PROMOTIONAL_EVENT_PROMO)
            assertThat(tooltipText).isEqualTo("$MARKET_MATCH_TOOLTIP_KEY|25.0")
            assertThat(brandToken).isEqualTo(this@CheckoutLineItemsBuilderV2Test.brandToken.id)
        }
    }

    @Test
    fun `buildBrandLineItems uses the preorder exclusion tooltip when a preorder excluding promo has a preorder in cart`() {
        val lineItems = marketPromoBrandLineItems(
            excludesPreorders = true,
            hasPreorderBrandOrder = true,
        )

        assertThat(lineItems.single { it.name == MARKET_MATCH_LINE_NAME }.tooltipText)
            .isEqualTo("$MARKET_MATCH_EXCLUDING_PREORDER_TOOLTIP_KEY|25.0")
    }

    @Test
    fun `buildBrandLineItems keeps the plain market match tooltip when a preorder excluding promo has no preorder in cart`() {
        val lineItems = marketPromoBrandLineItems(excludesPreorders = true)

        assertThat(lineItems.single { it.name == MARKET_MATCH_LINE_NAME }.tooltipText)
            .isEqualTo("$MARKET_MATCH_TOOLTIP_KEY|25.0")
    }

    @Test
    fun `buildBrandLineItems omits the market match line when the brand promo is not matched`() {
        val lineItems = marketPromoBrandLineItems(includeMarketMatchDiscount = false)
        val promotionalEventPromoNames = lineItems
            .filter { it.style == LineItemStyle.FAIRE_PROMOTIONAL_EVENT_PROMO }
            .map { it.name }

        assertThat(lineItems).noneMatch { it.name == MARKET_MATCH_LINE_NAME }
        assertThat(promotionalEventPromoNames).containsExactly(BRAND_PROMO_LINE_NAME)
    }

    @Test
    fun `buildBrandLineItems styles a non market brand promo discount as a brand promo without a tooltip`() {
        val lineItems = marketPromoBrandLineItems(
            promotionalEventType = null,
            includeMarketMatchDiscount = false,
        )

        with(lineItems.single { it.name == BRAND_PROMO_LINE_NAME }) {
            assertThat(style).isEqualTo(LineItemStyle.BRAND_PROMO)
            assertThat(tooltipText).isNull()
        }
    }

    @Test
    fun `buildGeneralLineItems uses Shipping copy without tooltip on cart page for flat-rate Faire funded retailer`() {
        faireFundedGuaranteedShippingEligibilityChecker.apply {
            isEligible = true
            onFlatRate = true
        }
        val calculatedOrder = calculatedOrder(
            freeShippingReason = null,
            shippingCost = moneyOf(10_00L, CurrencyUnit.USD),
            includeEstimatedShipment = false,
        )

        val shippingLineItem = buildGeneralShippingLineItem(
            calculatedOrder = calculatedOrder,
            isCartPage = true,
        )

        with(shippingLineItem) {
            assertThat(name).isEqualTo("checkout_line_items.shipping")
            assertThat(value_).isEqualTo("checkout_line_items.tbd")
            assertThat(valueMoney).isNull()
            assertThat(tooltipText).isNull()
            assertThat(style).isEqualTo(LineItemStyle.SHIPPING_ESTIMATE)
            assertThat(isLoading).isFalse()
        }
    }

    @Test
    fun `buildGeneralLineItems uses Shipping copy without tooltip on cart page for guaranteed Faire funded retailer`() {
        faireFundedGuaranteedShippingEligibilityChecker.apply {
            isEligible = true
            onGuaranteed = true
        }
        val calculatedOrder = calculatedOrder(
            freeShippingReason = null,
            shippingCost = moneyOf(10_00L, CurrencyUnit.USD),
            includeEstimatedShipment = false,
        )

        val shippingLineItem = buildGeneralShippingLineItem(
            calculatedOrder = calculatedOrder,
            isCartPage = true,
        )

        with(shippingLineItem) {
            assertThat(name).isEqualTo("checkout_line_items.shipping")
            assertThat(tooltipText).isNull()
            assertThat(style).isEqualTo(LineItemStyle.SHIPPING_ESTIMATE)
        }
    }

    @Test
    fun `buildGeneralLineItems keeps estimated shipping copy off the cart page even for Faire funded retailer`() {
        faireFundedGuaranteedShippingEligibilityChecker.apply {
            isEligible = true
            onFlatRate = true
            onGuaranteed = true
        }
        val calculatedOrder = calculatedOrder(
            freeShippingReason = null,
            shippingCost = moneyOf(10_00L, CurrencyUnit.USD),
            includeEstimatedShipment = false,
        )

        val shippingLineItem = buildGeneralShippingLineItem(
            calculatedOrder = calculatedOrder,
            isCartPage = false,
        )

        with(shippingLineItem) {
            assertThat(name).isEqualTo("checkout_line_items.estimated_shipping_cost.short")
            assertThat(tooltipText).isEqualTo("checkout_line_items.estimated_shipping_cost.tooltip")
            assertThat(style).isEqualTo(LineItemStyle.SHIPPING_ESTIMATE)
        }
    }

    @Test
    fun `buildGeneralLineItems keeps estimated shipping copy on cart page when retailer is not Faire funded`() {
        val calculatedOrder = calculatedOrder(
            freeShippingReason = null,
            shippingCost = moneyOf(10_00L, CurrencyUnit.USD),
            includeEstimatedShipment = false,
        )

        val shippingLineItem = buildGeneralShippingLineItem(
            calculatedOrder = calculatedOrder,
            isCartPage = true,
        )

        with(shippingLineItem) {
            assertThat(name).isEqualTo("checkout_line_items.estimated_shipping_cost.short")
            assertThat(tooltipText).isEqualTo("checkout_line_items.estimated_shipping_cost.tooltip")
            assertThat(style).isEqualTo(LineItemStyle.SHIPPING_ESTIMATE)
        }
    }

    private fun buildGeneralShippingLineItem(
        calculatedOrder: CalculatedOrder,
        isCartPage: Boolean,
    ): OrderSummaryLineItem = builder.buildGeneralLineItems(
        retailer = retailer,
        displayCurrency = CurrencyUnit.USD,
        calculatedOrder = calculatedOrder,
        addSubTotalLineItem = false,
        hasFreeShippingFirstOrderIncentive = false,
        isBrandCartSummary = false,
        isCartPage = isCartPage,
        minimumAmountByBrandToken = mapOf(brandToken to moneyOf(0L, CurrencyUnit.USD)),
        totalBrokerageFees = moneyOf(0L, CurrencyUnit.USD),
        destinationCountry = null,
        isDutiesTaxesFeesLoading = false,
        isFaireSourceCart = false,
    ).single { it.style == LineItemStyle.SHIPPING_ESTIMATE }

    private fun buildInsiderBenefitNames(): List<String?> {
        val shippingOrder = insiderCalculatedOrder(brandCount = 1)
        val shippingName = builder.buildBrandLineItems(
            calculatedOrder = shippingOrder,
            displayCurrency = CurrencyUnit.USD,
            retailer = retailer,
            hasFreeShippingFirstOrderIncentive = false,
            isBrandCartSummary = true,
            minimumAmountByBrandToken = shippingOrder.zeroBrandMinimums(),
        ).single { it.style == LineItemStyle.INSIDER_BENEFIT }.name

        val dutiesOrder = calculatedOrder(
            freeShippingReason = null,
            freeDutiesReason = INSIDER_FREE_DUTIES,
            shippingCost = moneyOf(0L, CurrencyUnit.USD),
        )
        val dutiesName = builder.buildBrandLineItems(
            calculatedOrder = dutiesOrder,
            displayCurrency = CurrencyUnit.USD,
            retailer = retailer,
            hasFreeShippingFirstOrderIncentive = false,
            isBrandCartSummary = true,
            minimumAmountByBrandToken = dutiesOrder.zeroBrandMinimums(),
        ).single { it.style == LineItemStyle.INSIDER_BENEFIT }.name

        return listOf(shippingName, dutiesName)
    }

    @Test
    fun `getShippingValue returns TBD when shipping cost is null`() {
        every { stringTranslator.get("checkout_line_items.tbd") } returns "TBD"

        val result = builder.getShippingValue(
            shippingCost = null,
            shippingMoney = null,
            retailerHasAddress = true,
        )

        assertThat(result).isEqualTo("TBD")
    }

    @Test
    fun `getShippingValue returns TBD when shipping cost is null even without a retailer address`() {
        every { stringTranslator.get("checkout_line_items.tbd") } returns "TBD"

        val result = builder.getShippingValue(
            shippingCost = null,
            shippingMoney = null,
            retailerHasAddress = false,
        )

        assertThat(result).isEqualTo("TBD")
    }

    @Test
    fun `getShippingValue returns Free when shipping cost is zero`() {
        every { stringTranslator.get("checkout_line_items.free") } returns "Free"

        val result = builder.getShippingValue(
            shippingCost = 0L,
            shippingMoney = null,
            retailerHasAddress = true,
        )

        assertThat(result).isEqualTo("Free")
    }

    @Test
    fun `getShippingValue returns TBD when retailer has no address and cost is positive`() {
        every { stringTranslator.get("checkout_line_items.tbd") } returns "TBD"

        val result = builder.getShippingValue(
            shippingCost = 10_00L,
            shippingMoney = null,
            retailerHasAddress = false,
        )

        assertThat(result).isEqualTo("TBD")
    }

    @Test
    fun `getShippingValue returns formatted money when cost is positive and retailer has address`() {
        val money = moneyOf(10_00L, CurrencyUnit.USD)
        every { moneyFormatter.format(money) } returns "$10.00"

        val result = builder.getShippingValue(
            shippingCost = 10_00L,
            shippingMoney = money,
            retailerHasAddress = true,
        )

        assertThat(result).isEqualTo("$10.00")
    }

    @Test
    fun `getShippingMoney returns null when retailer has no address`() {
        val result = builder.getShippingMoney(
            shippingCost = 10_00L,
            retailerCurrency = CurrencyUnit.USD,
            displayCurrency = CurrencyUnit.USD,
            retailerHasAddress = false,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `getShippingMoney returns null when shipping cost is zero`() {
        val result = builder.getShippingMoney(
            shippingCost = 0L,
            retailerCurrency = CurrencyUnit.USD,
            displayCurrency = CurrencyUnit.USD,
            retailerHasAddress = true,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `getShippingMoney returns null when shipping cost is null`() {
        val result = builder.getShippingMoney(
            shippingCost = null,
            retailerCurrency = CurrencyUnit.USD,
            displayCurrency = CurrencyUnit.USD,
            retailerHasAddress = true,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `getShippingMoney returns converted money when cost is positive and retailer has address`() {
        every { moneyChanger.convert(moneyOf(3_00L, CurrencyUnit.USD), CurrencyUnit.CAD) } returns
            moneyOf(6_00L, CurrencyUnit.CAD)

        val result = builder.getShippingMoney(
            shippingCost = 3_00L,
            retailerCurrency = CurrencyUnit.USD,
            displayCurrency = CurrencyUnit.CAD,
            retailerHasAddress = true,
        )

        assertThat(result).isEqualTo(moneyOf(6_00L, CurrencyUnit.CAD))
    }

    @Test
    fun `buildBrandLineItems tooltips an exclusivity credit with the unused balance carried on the discount`() {
        val lineItem = brandSpecificCreditLineItem(
            creditType = EXCLUSIVITY,
            unusedAmount = moneyOf(25_00L, CurrencyUnit.USD),
        )

        assertThat(lineItem.tooltipText)
            .isEqualTo("checkout_line_items.exclusivity_credit.tooltip|Brand, $25.00, Jan 1, 2027")
    }

    @Test
    fun `buildBrandLineItems tooltips a volume pricing credit with the unused balance carried on the discount`() {
        val lineItem = brandSpecificCreditLineItem(
            creditType = VOLUME_PRICING,
            unusedAmount = moneyOf(25_00L, CurrencyUnit.USD),
        )

        assertThat(lineItem.tooltipText)
            .isEqualTo("checkout_line_items.volume_pricing_credit.tooltip|$25.00, Jan 1, 2027")
    }

    @Test
    fun `buildBrandLineItems omits the credit tooltip when the discount carries no unused balance`() {
        val lineItem = brandSpecificCreditLineItem(
            creditType = EXCLUSIVITY,
            unusedAmount = null,
        )

        assertThat(lineItem.tooltipText).isNull()
    }

    private fun brandSpecificCreditLineItem(
        creditType: BrandSpecificCreditType,
        unusedAmount: FaireMoney?,
    ): OrderSummaryLineItem {
        every { moneyFormatter.format(moneyOf(25_00L, CurrencyUnit.USD)) } returns "$25.00"
        every { dateFormatter.format(CREDIT_EXPIRES_AT, SHORT_DATE_WITH_YEAR) } returns "Jan 1, 2027"

        val discount = BrandDiscount(
            type = BrandDiscount.Type.BRAND_SPECIFIC_CREDIT,
            retailerToken = retailerToken.id,
            brandToken = brandToken.id,
            brandName = "Brand",
            expiresAt = CREDIT_EXPIRES_AT.millis,
            appliedBrandSpecificCreditToken = Token.generate<BRAND_SPECIFIC_CREDIT>().id,
            appliedBrandSpecificCreditType = creditType,
            appliedBrandSpecificCreditUnusedAmount = unusedAmount,
        )
        val calculatedOrder = CalculatedOrder(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            brandOrdersGroups = mapOf(
                brandToken to CalculatedBrandOrdersGroup(
                    retailerToken = retailerToken,
                    retailerCurrency = CurrencyUnit.USD,
                    brandToken = brandToken,
                    brandName = "Brand",
                    brandOrders = listOf(
                        calculatedBrandOrder(
                            brandToken = brandToken,
                            evaluatedOrderLevelDiscounts = listOf(
                                EvaluatedBrandDiscount.create(
                                    brandDiscount = discount,
                                    evaluatedRetailerAmount = moneyOf(10_00L, CurrencyUnit.USD),
                                ),
                            ),
                        ),
                    ),
                    appliedBrandPromos = listOf(),
                    rawShippingEstimates = mapOf(),
                    freeDutiesReason = null,
                ),
            ),
        )

        return builder.buildBrandLineItems(
            calculatedOrder = calculatedOrder,
            displayCurrency = CurrencyUnit.USD,
            retailer = retailer,
            hasFreeShippingFirstOrderIncentive = false,
            isBrandCartSummary = true,
            minimumAmountByBrandToken = calculatedOrder.zeroBrandMinimums(),
        ).single { it.style == LineItemStyle.BRAND_PROMO }
    }

    private fun CalculatedOrder.zeroBrandMinimums(): Map<Token<BRAND>, FaireMoney> =
        brandOrdersGroups.keys.associateWith { moneyOf(0L, CurrencyUnit.USD) }

    private fun marketPromoBrandLineItems(
        promotionalEventType: PromotionalEventType? = FAIRE_MARKET_JULY_2026,
        excludesPreorders: Boolean = false,
        hasPreorderBrandOrder: Boolean = false,
        includeMarketMatchDiscount: Boolean = true,
    ): List<OrderSummaryLineItem> {
        val calculatedOrder = marketPromoCalculatedOrder(
            promotionalEventType = promotionalEventType,
            excludesPreorders = excludesPreorders,
            hasPreorderBrandOrder = hasPreorderBrandOrder,
            includeMarketMatchDiscount = includeMarketMatchDiscount,
        )
        return builder.buildBrandLineItems(
            calculatedOrder = calculatedOrder,
            displayCurrency = CurrencyUnit.USD,
            retailer = retailer,
            hasFreeShippingFirstOrderIncentive = false,
            isBrandCartSummary = true,
            minimumAmountByBrandToken = calculatedOrder.zeroBrandMinimums(),
        )
    }

    private fun marketPromoCalculatedOrder(
        promotionalEventType: PromotionalEventType?,
        excludesPreorders: Boolean,
        hasPreorderBrandOrder: Boolean,
        includeMarketMatchDiscount: Boolean,
    ): CalculatedOrder {
        val appliedBrandPromo = BrandPromo(
            code = "BRAND",
            brandToken = brandToken.id,
            discountBps = 15_00L,
            promotionalEventType = promotionalEventType,
            shipAvailability = ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED.takeIf { excludesPreorders },
        )
        val discounts = listOfNotNull(
            EvaluatedBrandDiscount.create(
                brandDiscount = brandDiscount(BrandDiscount.Type.BRAND_PROMO, 15_00L, appliedBrandPromo),
                evaluatedRetailerAmount = moneyOf(15_00L, CurrencyUnit.USD),
            ),
            EvaluatedBrandDiscount.create(
                brandDiscount = brandDiscount(MARKET_MATCH_DISCOUNT_TYPE, 10_00L, appliedBrandPromo),
                evaluatedRetailerAmount = moneyOf(10_00L, CurrencyUnit.USD),
            ).takeIf { includeMarketMatchDiscount },
        )
        val brandOrders = listOfNotNull(
            calculatedBrandOrder(brandToken = brandToken, evaluatedOrderLevelDiscounts = discounts),
            calculatedBrandOrder(brandToken = brandToken, isPreorder = true)
                .takeIf { hasPreorderBrandOrder },
        )
        return CalculatedOrder(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            brandOrdersGroups = mapOf(
                brandToken to CalculatedBrandOrdersGroup(
                    retailerToken = retailerToken,
                    retailerCurrency = CurrencyUnit.USD,
                    brandToken = brandToken,
                    brandName = "Brand",
                    brandOrders = brandOrders,
                    appliedBrandPromos = listOf(),
                    rawShippingEstimates = mapOf(),
                    freeDutiesReason = null,
                ),
            ),
        )
    }

    private fun calculatedBrandOrder(
        brandToken: Token<BRAND>,
        brandName: String = "Brand",
        isPreorder: Boolean = false,
        freeDutiesReason: FreeDutiesReason? = null,
        freeShippingReason: FreeShippingReason? = null,
        evaluatedOrderLevelDiscounts: List<EvaluatedBrandDiscount> = listOf(),
        shipments: List<CalculatedShipmentItem> = listOf(),
        upfrontDutiesTaxesFees: List<TaxDetail> = listOf(),
    ): CalculatedBrandOrder = CalculatedBrandOrder(
        retailerToken = retailerToken,
        brandToken = brandToken,
        brandName = brandName,
        items = listOf(),
        retailerCurrency = CurrencyUnit.USD,
        brandCurrency = CurrencyUnit.USD,
        brandToRetailerExchangeRate = CurrencyConversionRate(
            fromCurrency = CurrencyUnit.USD.code,
            toCurrency = CurrencyUnit.USD.code,
            rate = 1.0,
        ),
        isPreorder = isPreorder,
        shippingWindow = null,
        freeDutiesReason = freeDutiesReason,
        freeShippingReason = freeShippingReason,
        evaluatedOrderLevelDiscounts = evaluatedOrderLevelDiscounts,
        taxItems = listOf(),
        retailerBalance = moneyOf(0L, CurrencyUnit.USD),
        shipments = shipments,
        upfrontDutiesTaxesFees = upfrontDutiesTaxesFees,
    )

    private fun brandDiscount(
        type: BrandDiscount.Type,
        amountBps: Long,
        appliedBrandPromo: BrandPromo,
    ): BrandDiscount = BrandDiscount(
        type = type,
        amountBps = amountBps,
        retailerToken = retailerToken.id,
        brandToken = brandToken.id,
        appliedBrandPromo = appliedBrandPromo,
    )

    private fun insiderCalculatedOrder(brandCount: Int): CalculatedOrder = multiBrandCalculatedOrder(
        brandTokens = (0 until brandCount).map { Token.generate() },
        freeShippingReason = INSIDER_MEMBERSHIP3_BY_RELATIONSHIP,
    )

    private fun brandOrdersGroup(
        brandToken: Token<BRAND>,
        freeShippingReason: FreeShippingReason?,
        shippingCost: FaireMoney,
    ): CalculatedBrandOrdersGroup {
        val brandOrder = calculatedBrandOrder(
            brandToken = brandToken,
            brandName = "Brand ${brandToken.id}",
            freeShippingReason = freeShippingReason,
            shipments = listOf(
                CalculatedShipmentItem(
                    shipmentItemToken = null,
                    retailerCost = shippingCost,
                    estimationSource = MODEL_GENERATED,
                ),
            ),
        )
        return CalculatedBrandOrdersGroup(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            brandToken = brandToken,
            brandName = "Brand ${brandToken.id}",
            brandOrders = listOf(brandOrder),
            appliedBrandPromos = listOf(),
            rawShippingEstimates = mapOf(
                null to ShippingCostEstimate(
                    expectedCost = shippingCost,
                    source = MODEL_GENERATED,
                ),
            ),
            freeDutiesReason = null,
        )
    }

    @Test
    fun `buildTotalLineItem leaves streamlined duties, taxes and fees out of the order total`() {
        every { retailerUpfrontDtfEligibilityChecker.isStreamlinedDtfEnabledForRetailer(retailerToken) } returns true

        val totalLineItem = buildTotalLineItemWithUpfrontDutiesTaxesFees(
            totalMoney = moneyOf(115_00L, CurrencyUnit.USD),
            upfrontDutiesTaxesFees = moneyOf(15_00L, CurrencyUnit.USD),
        )

        assertThat(totalLineItem.valueMoney).isEqualTo(moneyOf(100_00L, CurrencyUnit.USD))
    }

    @Test
    fun `buildTotalLineItem keeps upfront duties, taxes and fees in the order total when not streamlined`() {
        every { retailerUpfrontDtfEligibilityChecker.isStreamlinedDtfEnabledForRetailer(retailerToken) } returns false

        val totalLineItem = buildTotalLineItemWithUpfrontDutiesTaxesFees(
            totalMoney = moneyOf(115_00L, CurrencyUnit.USD),
            upfrontDutiesTaxesFees = moneyOf(15_00L, CurrencyUnit.USD),
        )

        assertThat(totalLineItem.valueMoney).isEqualTo(moneyOf(115_00L, CurrencyUnit.USD))
    }

    private fun buildTotalLineItemWithUpfrontDutiesTaxesFees(
        totalMoney: FaireMoney,
        upfrontDutiesTaxesFees: FaireMoney,
    ): OrderSummaryLineItem = builder.buildTotalLineItem(
        retailer = retailer,
        totalMoney = totalMoney,
        displayCurrency = CurrencyUnit.USD,
        useBrandTotalLabel = false,
        calculatedOrder = calculatedOrder(
            freeShippingReason = null,
            shippingCost = moneyOf(0L, CurrencyUnit.USD),
            includeEstimatedShipment = false,
            upfrontDutiesTaxesFees = listOf(TaxDetail(amount = upfrontDutiesTaxesFees)),
        ),
        hasDeferredShippingEstimates = false,
        minimumAmountByBrandToken = mapOf(brandToken to moneyOf(0L, CurrencyUnit.USD)),
    )

    private fun calculatedOrder(
        freeShippingReason: FreeShippingReason?,
        shippingCost: FaireMoney,
        includeEstimatedShipment: Boolean = true,
        freeDutiesReason: FreeDutiesReason? = null,
        upfrontDutiesTaxesFees: List<TaxDetail> = listOf(),
    ): CalculatedOrder {
        val brandOrder = calculatedBrandOrder(
            brandToken = brandToken,
            freeDutiesReason = freeDutiesReason,
            freeShippingReason = freeShippingReason,
            upfrontDutiesTaxesFees = upfrontDutiesTaxesFees,
            shipments = listOfNotNull(
                CalculatedShipmentItem(
                    shipmentItemToken = null,
                    retailerCost = shippingCost,
                    estimationSource = UPM_FAIRE_FUNDED_FLAT_RATE_SHIPPING,
                ).takeIf { includeEstimatedShipment },
            ),
        )
        return CalculatedOrder(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            brandOrdersGroups = mapOf(
                brandToken to CalculatedBrandOrdersGroup(
                    retailerToken = retailerToken,
                    retailerCurrency = CurrencyUnit.USD,
                    brandToken = brandToken,
                    brandName = "Brand",
                    brandOrders = listOf(brandOrder),
                    appliedBrandPromos = listOf(),
                    rawShippingEstimates = mapOf(
                        null to ShippingCostEstimate(
                            expectedCost = shippingCost,
                            source = UPM_FAIRE_FUNDED_FLAT_RATE_SHIPPING,
                        ),
                    ),
                    freeDutiesReason = freeDutiesReason,
                ),
            ),
        )
    }

    private fun buildBrandFreeDutiesLineItem(
        calculatedOrder: CalculatedOrder,
        hasFreeShippingFirstOrderIncentive: Boolean,
    ): OrderSummaryLineItem = builder.buildBrandLineItems(
        calculatedOrder = calculatedOrder,
        displayCurrency = CurrencyUnit.USD,
        retailer = retailer,
        hasFreeShippingFirstOrderIncentive = hasFreeShippingFirstOrderIncentive,
        isBrandCartSummary = true,
        minimumAmountByBrandToken = mapOf(brandToken to moneyOf(0L, CurrencyUnit.USD)),
    ).single { it.name in FREE_DUTIES_LINE_ITEM_NAMES }

    private fun buildBrandLineItemsWithDdp(
        calculatedOrder: CalculatedOrder,
        ddpCoveredDutiesBrandTokens: Set<Token<BRAND>>,
    ): List<OrderSummaryLineItem> = builder.buildBrandLineItems(
        calculatedOrder = calculatedOrder,
        displayCurrency = CurrencyUnit.USD,
        retailer = retailer,
        hasFreeShippingFirstOrderIncentive = false,
        isBrandCartSummary = true,
        minimumAmountByBrandToken = mapOf(brandToken to moneyOf(0L, CurrencyUnit.USD)),
        ddpCoveredDutiesBrandTokens = ddpCoveredDutiesBrandTokens,
    )

    private fun buildBrandDdpDutiesLineItem(
        calculatedOrder: CalculatedOrder,
        ddpCoveredDutiesBrandTokens: Set<Token<BRAND>>,
    ): OrderSummaryLineItem = buildBrandLineItemsWithDdp(
        calculatedOrder = calculatedOrder,
        ddpCoveredDutiesBrandTokens = ddpCoveredDutiesBrandTokens,
    ).single { it.name in FREE_DUTIES_LINE_ITEM_NAMES }

    private fun multiBrandCalculatedOrder(
        brandTokens: List<Token<BRAND>>,
        freeShippingReason: FreeShippingReason? = null,
    ): CalculatedOrder {
        val brandOrdersGroups = brandTokens.associateWith { token ->
            brandOrdersGroup(
                brandToken = token,
                freeShippingReason = freeShippingReason,
                shippingCost = moneyOf(0L, CurrencyUnit.USD),
            )
        }
        return CalculatedOrder(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            brandOrdersGroups = brandOrdersGroups,
        )
    }
}
