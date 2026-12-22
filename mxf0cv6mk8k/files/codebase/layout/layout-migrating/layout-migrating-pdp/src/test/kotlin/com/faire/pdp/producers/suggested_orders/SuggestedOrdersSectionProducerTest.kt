package com.faire.pdp.producers.suggested_orders

import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.ProductData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.computeDiscountAmount
import com.faire.core.money.minus
import com.faire.core.money.times
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.RecordedMetrics
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.FakeUserSessionCurrencyProvider
import com.faire.core.session.SessionData
import com.faire.localization.FaireDateFormat.SHORT_DATE_WITH_YEAR
import com.faire.localization.NoopDateFormatter
import com.faire.localization.NoopStringTranslator
import com.faire.money.FakeMoneyChanger
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_SUGGESTED_ORDERS_CAP
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715
import com.faire.pdp.producers.suggested_orders.ProductOrderHistory.PreviousOrder
import com.faire.pdp.producers.suggested_orders.ProductOrderHistory.PreviousOrderItem
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSuppression.IDENTICAL_OPTION_SET
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSuppression.NOTHING_ORDERABLE
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSuppression.NOTHING_RESOLVED
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSuppression.PRODUCT_CUSTOMIZABLE
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrdersSectionMetric
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrdersSuppressionMetric
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrdersSuppressionMetric.Labels.REASON
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrdersSuppressionMetric.Labels.SECTION_TYPE
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.ItemPromoPrice
import com.faire.proto.data.Product.SellingMethod
import com.faire.proto.data.SuggestedOrdersSectionTypeEnum.SuggestedOrdersSectionType
import com.faire.proto.data.SuggestedOrdersSectionTypeEnum.SuggestedOrdersSectionType.PREVIOUSLY_ORDERED
import com.faire.settings.Settings
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val SUGGESTED_ORDERS_CAP = 2

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class SuggestedOrdersSectionProducerTest {
    private val settings = mockk<Settings>()

    private val moneyChanger = FakeMoneyChanger()

    private val producer = producerShowing(CurrencyUnit.USD)

    private fun producerShowing(currency: CurrencyUnit): SuggestedOrdersSectionProducer = SuggestedOrdersSectionProducer(
        dateFormatter = NoopDateFormatter(),
        moneyChanger = moneyChanger,
        settings = settings,
        stringTranslator = NoopStringTranslator(),
        suggestedOrderSummaryFormatter = SuggestedOrderSummaryFormatter(NoopStringTranslator()),
        userSessionCurrencyProvider = FakeUserSessionCurrencyProvider(currency),
    )

    private val sessionData = FakeRetailerSessionData(retailerToken = Token.generate())
    private val promoProductData = setOf(
        ProductData(
            brandToken = Token.generate<BRAND>(),
            productToken = Token.generate<PRODUCT>(),
            testerPrice = null,
        ),
    )
    private val redOptionToken = Token.generate<PRODUCT_OPTION>()
    private val blueOptionToken = Token.generate<PRODUCT_OPTION>()
    private val smallOptionToken = Token.generate<PRODUCT_OPTION>()
    private val largeOptionToken = Token.generate<PRODUCT_OPTION>()
    private val prepackToken = Token.generate<PREPACK>()
    private val prepackOptionToken = prepackToken.id.toToken<PRODUCT_OPTION>()

    private val productView = SuggestedOrdersProductView(
        optionsByToken = mapOf(
            redOptionToken to option(redOptionToken, displayName = "Red", wholesaleCents = 1_000, retailCents = 2_500),
            blueOptionToken to option(blueOptionToken, displayName = "Blue", wholesaleCents = 500, retailCents = 1_250),
        ),
        prepacksByToken = mapOf(),
        productName = "Product",
        productImages = listOf(
            Image(token = Token.generate<IMAGE>().id, url = "product.jpg", type = Image.Type.PRODUCT),
        ),
        openSizingMinimumOrderQuantity = null,
        productMinimumOrderQuantity = null,
        allowsSalesWhenOutOfStock = false,
        hasCustomizations = false,
    )

    private val posOnHand = RetailerPosOnHand(
        posType = RetailerPosType.SHOPIFY,
        onHandByProductOptionToken = mapOf(redOptionToken to 4L),
    )

    @BeforeEach
    fun setUp() {
        RecordedMetrics.clear()
        every { settings.get(sessionData, QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727) } returns true
        every { settings.get(sessionData, QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715) } returns true
        every { settings.get(QUICK_ADD_PREVIOUS_QUANTITIES_SUGGESTED_ORDERS_CAP) } returns SUGGESTED_ORDERS_CAP
    }

    @Test
    fun `returns no section for a retailer in the experiment control but still assigns on view`() {
        every { settings.get(sessionData, QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715) } returns false

        val output = produce(orderHistory(previousOrder()))

        assertThat(output.section).isNull()
        assertThat(output.settingToAssign).isEqualTo(QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715)
        assertThatMetric(SuggestedOrdersSectionMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `counts a returned previously ordered section`() {
        val output = produce(orderHistory(previousOrder()))

        assertThat(output.section).isNotNull()
        assertThatMetric(SuggestedOrdersSectionMetric)
            .withLabels(SuggestedOrdersSectionMetric.Labels.SECTION_TYPE withValue PREVIOUSLY_ORDERED)
            .hasCountOf(1)
    }

    @Test
    fun `returns no section for a session with no retailer`() {
        val output = produce(orderHistory(previousOrder()), sessionData = FakeLoggedOutSessionData)

        assertThat(output.section).isNull()
        assertThat(output.settingToAssign).isNull()
    }

    @Test
    fun `returns no section when the data loading toggle is off`() {
        every { settings.get(sessionData, QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727) } returns false

        val output = produce(orderHistory(previousOrder()))

        assertThat(output.section).isNull()
        assertThat(output.settingToAssign).isNull()
    }

    @Test
    fun `returns no section when the retailer has no order history for the product`() {
        val output = produce(productOrderHistory = null)

        assertThat(output.section).isNull()
        assertThat(output.settingToAssign).isNull()
    }

    @Test
    fun `returns no section when the order history is empty`() {
        val output = produce(ProductOrderHistory(orders = listOf()))

        assertThat(output.section).isNull()
        assertThat(output.settingToAssign).isNull()
    }

    @Test
    fun `returns no section when the product view was not loaded`() {
        val output = produce(orderHistory(previousOrder()), productView = null)

        assertThat(output.section).isNull()
        assertThat(output.settingToAssign).isNull()
    }

    @Test
    fun `returns no section when the product carries a customization`() {
        val output = produce(
            orderHistory(previousOrder()),
            productView = productView.copy(hasCustomizations = true),
        )

        assertThat(output.section).isNull()
        assertThat(output.settingToAssign).isNull()
        assertThatMetric(SuggestedOrdersSuppressionMetric)
            .withLabels(REASON withValue PRODUCT_CUSTOMIZABLE, SECTION_TYPE withValue PREVIOUSLY_ORDERED)
            .hasCountOf(1)
    }

    @Test
    fun `does not count a customization suppression when no card would have rendered`() {
        val output = produce(
            orderHistory(
                previousOrder(
                    items = listOf(
                        PreviousOrderItem(
                            productOptionToken = Token.generate(),
                            quantity = 1L,
                            prepackToken = null,
                        ),
                    ),
                ),
            ),
            productView = productView.copy(hasCustomizations = true),
        )

        assertThat(output.section).isNull()
        assertThat(output.settingToAssign).isNull()
        assertThatMetric(SuggestedOrdersSuppressionMetric)
            .withLabels(REASON withValue NOTHING_RESOLVED, SECTION_TYPE withValue PREVIOUSLY_ORDERED)
            .hasCountOf(1)
        assertThatMetric(SuggestedOrdersSuppressionMetric)
            .withLabels(REASON withValue PRODUCT_CUSTOMIZABLE, SECTION_TYPE withValue PREVIOUSLY_ORDERED)
            .recordedNoMetrics()
    }

    @Test
    fun `carries the pos type and the section title`() {
        val section = produce(orderHistory(previousOrder())).section!!

        with(section) {
            assertThat(title).isNotBlank()
            assertThat(suggestedOrders.single().optionGroups.single().title).isEqualTo(title)
            assertThat(pos!!.type).isEqualTo(RetailerPosType.SHOPIFY)
            assertThat(pos!!.quantity).isEqualTo(4)
        }
    }

    @Test
    fun `marks the section as previously ordered`() {
        val section = produce(orderHistory(previousOrder())).section!!

        assertThat(section.sectionType).isEqualTo(SuggestedOrdersSectionType.PREVIOUSLY_ORDERED)
    }

    @Test
    fun `combines the section pos on hand across every variant of the product`() {
        val section = produce(
            productOrderHistory = orderHistory(previousOrder()),
            retailerPosOnHand = RetailerPosOnHand(
                posType = RetailerPosType.SHOPIFY,
                onHandByProductOptionToken = mapOf(
                    redOptionToken to 4L,
                    blueOptionToken to 3L,
                    smallOptionToken to 5L,
                ),
            ),
        ).section!!

        assertThat(section.pos!!.quantity).isEqualTo(12)
    }

    @Test
    fun `clamps a negative variant count out of the combined section pos on hand`() {
        val section = produce(
            productOrderHistory = orderHistory(previousOrder()),
            retailerPosOnHand = RetailerPosOnHand(
                posType = RetailerPosType.SHOPIFY,
                onHandByProductOptionToken = mapOf(redOptionToken to -1L, blueOptionToken to 3L),
            ),
        ).section!!

        assertThat(section.pos!!.quantity).isEqualTo(3)
    }

    @Test
    fun `omits the section pos when the retailer has no pos on hand for the product`() {
        val section = produce(orderHistory(previousOrder()), retailerPosOnHand = null).section!!

        assertThat(section.pos).isNull()
        assertThat(section.suggestedOrders.single().optionGroups.single().options.map { it.pos }).containsOnlyNulls()
    }

    @Test
    fun `maps each ordered option onto a suggested order option`() {
        val section = produce(orderHistory(previousOrder())).section!!

        val options = section.suggestedOrders.single().optionGroups.single().options
        assertThat(options.map { it.optionToken }).containsExactly(redOptionToken.id, blueOptionToken.id)
        assertThat(options.map { it.title }).containsExactly("Red", "Blue")
        assertThat(options.map { it.quantity }).containsExactly(3, 2)
        assertThat(options.map { it.disabledReason }).containsOnlyNulls()
    }

    @Test
    fun `labels a product-without-variants option with the product name when displayName is blank`() {
        val defaultOptionToken = Token.generate<PRODUCT_OPTION>()
        val section = produce(
            productOrderHistory = orderHistory(
                PreviousOrder(
                    brandOrderToken = Token.generate(),
                    orderedAt = DateTime(2026, 6, 15, 0, 0, 0),
                    items = listOf(
                        PreviousOrderItem(productOptionToken = defaultOptionToken, quantity = 13L, prepackToken = null),
                    ),
                ),
            ),
            productView = SuggestedOrdersProductView(
                optionsByToken = mapOf(
                    defaultOptionToken to option(
                        token = defaultOptionToken,
                        displayName = "  ",
                        wholesaleCents = 800,
                        retailCents = 1_800,
                    ),
                ),
                prepacksByToken = mapOf(),
                productName = "Heavy Hightide Short",
                productImages = listOf(),
                openSizingMinimumOrderQuantity = null,
                productMinimumOrderQuantity = null,
                allowsSalesWhenOutOfStock = false,
                hasCustomizations = false,
            ),
            retailerPosOnHand = null,
        ).section!!

        val suggestedOrder = section.suggestedOrders.single()
        assertThat(suggestedOrder.orderSummary).isEqualTo("pdp.suggested_orders.order_summary.item_count:count=13")
        with(suggestedOrder.optionGroups.single().options.single()) {
            assertThat(optionToken).isEqualTo(defaultOptionToken.id)
            assertThat(title).isEqualTo("Heavy Hightide Short")
            assertThat(quantity).isEqualTo(13)
        }
    }

    @Test
    fun `carries the pos on hand quantity for the options the retailer stocks`() {
        val section = produce(orderHistory(previousOrder())).section!!

        val posByOptionToken = section.suggestedOrders.single().optionGroups.single().options
            .associate { it.optionToken to it.pos }
        with(posByOptionToken.getValue(redOptionToken.id)!!) {
            assertThat(quantity).isEqualTo(4)
            assertThat(type).isEqualTo(RetailerPosType.SHOPIFY)
        }
        assertThat(posByOptionToken[blueOptionToken.id]).isNull()
    }

    @Test
    fun `sums the pos on hand across a prepack's members`() {
        val section = produce(
            productOrderHistory = orderHistory(previousOrder(items = prepackItems())),
            productView = prepackProductView(),
            retailerPosOnHand = RetailerPosOnHand(
                posType = RetailerPosType.SHOPIFY,
                onHandByProductOptionToken = mapOf(smallOptionToken to 4L, largeOptionToken to 2L),
            ),
        ).section!!

        with(section.suggestedOrders.single().optionGroups.single().options.single()) {
            assertThat(optionToken).isEqualTo(prepackOptionToken.id)
            assertThat(pos!!.quantity).isEqualTo(6)
            assertThat(pos!!.type).isEqualTo(RetailerPosType.SHOPIFY)
        }
    }

    @Test
    fun `omits a prepack row's pos when the retailer stocks none of its members`() {
        val section = produce(
            productOrderHistory = orderHistory(previousOrder(items = prepackItems())),
            productView = prepackProductView(),
            retailerPosOnHand = RetailerPosOnHand(
                posType = RetailerPosType.SHOPIFY,
                onHandByProductOptionToken = mapOf(redOptionToken to 4L),
            ),
        ).section!!

        assertThat(section.suggestedOrders.single().optionGroups.single().options.single().pos).isNull()
    }

    @Test
    fun `clamps negative pos on hand quantities to zero for the uint32 wire field`() {
        val section = produce(
            productOrderHistory = orderHistory(previousOrder()),
            retailerPosOnHand = RetailerPosOnHand(
                posType = RetailerPosType.SHOPIFY,
                onHandByProductOptionToken = mapOf(redOptionToken to -1L),
            ),
        ).section!!

        val posByOptionToken = section.suggestedOrders.single().optionGroups.single().options
            .associate { it.optionToken to it.pos }
        assertThat(posByOptionToken.getValue(redOptionToken.id)!!.quantity).isEqualTo(0)
        assertThat(posByOptionToken[blueOptionToken.id]).isNull()
    }

    @Test
    fun `sums the wholesale and retail totals across the ordered options`() {
        val section = produce(orderHistory(previousOrder())).section!!

        with(section.suggestedOrders.single()) {
            assertThat(orderTotal!!.amountCents).isEqualTo(4_000L)
            assertThat(msrpTotal!!.amountCents).isEqualTo(10_000L)
        }
    }

    /**
     * A brand only prices its listing in the geos it sells to, so a retailer elsewhere would be
     * quoted the brand's currency rather than their own.
     */
    @Test
    fun `converts the totals into the retailer's currency`() {
        val section = produce(
            productOrderHistory = orderHistory(previousOrder()),
            producer = producerShowing(CurrencyUnit.CAD),
        ).section!!

        // The fake rates put USD to CAD at 1.30, against USD totals of 4,000 and 10,000.
        with(section.suggestedOrders.single()) {
            assertThat(orderTotal!!.currency).isEqualTo("CAD")
            assertThat(orderTotal!!.amountCents).isEqualTo(5_200L)
            assertThat(msrpTotal!!.currency).isEqualTo("CAD")
            assertThat(msrpTotal!!.amountCents).isEqualTo(13_000L)
        }
    }

    /**
     * A brand prices each listing only in the geos it sells that listing to, so one order can hold
     * rows quoted in different currencies. Summing before converting would fail on the mismatch,
     * so every row is converted on its own and the totals added afterwards.
     */
    @Test
    fun `converts each row from its own currency before totalling`() {
        val section = produce(
            productOrderHistory = orderHistory(previousOrder()),
            productView = productView.copy(
                optionsByToken = mapOf(
                    redOptionToken to option(redOptionToken, "Red", wholesaleCents = 1_000, retailCents = 2_500),
                    blueOptionToken to option(
                        blueOptionToken,
                        "Blue",
                        wholesaleCents = 500,
                        retailCents = 1_240,
                        currency = "CAD",
                    ),
                ),
            ),
            producer = producerShowing(CurrencyUnit.EUR),
        ).section!!

        // The fake rates put USD to EUR at 0.8 and CAD to EUR at 0.65, on three Red and two Blue.
        with(section.suggestedOrders.single()) {
            assertThat(orderTotal).isEqualTo(FaireMoney(amountCents = 3_050L, currency = "EUR"))
            assertThat(msrpTotal).isEqualTo(FaireMoney(amountCents = 7_612L, currency = "EUR"))
        }
    }

    /**
     * The wholesale total is what the retailer would be charged, so it carries the discount the
     * product's own promo gives. MSRP is what they would resell at and is not the brand's to
     * discount.
     */
    @Test
    fun `discounts the wholesale total by the product's own promo`() {
        val section = produce(orderHistory(previousOrder()), promoCalculator = promoCalculator(discountBps = 1_500)).section!!

        with(section.suggestedOrders.single()) {
            assertThat(orderTotal!!.amountCents).isEqualTo(3_400L)
            assertThat(msrpTotal!!.amountCents).isEqualTo(10_000L)
        }
    }

    /**
     * A calculator is built whenever any product in the request is on promotion, so one being
     * present says nothing about this product. It answers null for a product the retailer has no
     * promo on, and the undiscounted price stands.
     */
    @Test
    fun `leaves the totals alone when the product itself is on no promo`() {
        val noPromo = mockk<BrandProductPromoPriceCalculator> {
            every { calculateProductOptionPromoPrice(any(), any(), any(), any()) } returns null
        }

        val section = produce(orderHistory(previousOrder()), promoCalculator = noPromo).section!!

        with(section.suggestedOrders.single()) {
            assertThat(orderTotal!!.amountCents).isEqualTo(4_000L)
            assertThat(msrpTotal!!.amountCents).isEqualTo(10_000L)
        }
    }

    /** Discounting each unit and multiplying out would total 8,530 rather than the cart's 8,526. */
    @Test
    fun `discounts the line rather than each unit`() {
        val oddlyPricedOption = Token.generate<PRODUCT_OPTION>()

        val section = produce(
            productOrderHistory = orderHistory(
                previousOrder(
                    items = listOf(
                        PreviousOrderItem(productOptionToken = oddlyPricedOption, quantity = 10L, prepackToken = null),
                    ),
                ),
            ),
            productView = productView.copy(
                optionsByToken = mapOf(
                    oddlyPricedOption to option(
                        token = oddlyPricedOption,
                        displayName = "Odd",
                        wholesaleCents = 1_003,
                        retailCents = 2_500,
                    ),
                ),
            ),
            promoCalculator = promoCalculator(discountBps = 1_500),
        ).section!!

        assertThat(section.suggestedOrders.single().orderTotal!!.amountCents).isEqualTo(8_526L)
    }

    /** Pricing the pack as one line would total 1,887 rather than the cart's 1,888. */
    @Test
    fun `prices a prepack over the member lines the cart would hold`() {
        val section = produce(
            productOrderHistory = orderHistory(previousOrder(items = oddlyPricedPrepackItems())),
            productView = oddlyPricedPrepackProductView(),
            promoCalculator = promoCalculator(discountBps = 1_500),
        ).section!!

        with(section.suggestedOrders.single()) {
            assertThat(orderTotal!!.amountCents).isEqualTo(1_888L)
            assertThat(msrpTotal!!.amountCents).isEqualTo(5_600L)
        }
    }

    @Test
    fun `prices a prepack as one pack when its members are gone from the product`() {
        val section = produce(
            productOrderHistory = orderHistory(previousOrder(items = prepackItems())),
            productView = prepackProductView().copy(optionsByToken = mapOf()),
            promoCalculator = promoCalculator(discountBps = 1_500),
        ).section!!

        with(section.suggestedOrders.single()) {
            assertThat(orderTotal!!.amountCents).isEqualTo(6_800L)
            assertThat(msrpTotal!!.amountCents).isEqualTo(20_000L)
        }
    }

    @Test
    fun `prices a prepack as one pack when a member carries no price of its own`() {
        val view = prepackProductView()
        val unpricedSmall = view.optionsByToken.getValue(smallOptionToken).copy(wholesalePrice = null)

        val section = produce(
            productOrderHistory = orderHistory(previousOrder(items = prepackItems())),
            productView = view.copy(optionsByToken = view.optionsByToken + (smallOptionToken to unpricedSmall)),
            promoCalculator = promoCalculator(discountBps = 1_500),
        ).section!!

        with(section.suggestedOrders.single()) {
            assertThat(orderTotal!!.amountCents).isEqualTo(6_800L)
            assertThat(msrpTotal!!.amountCents).isEqualTo(20_000L)
        }
    }

    /** Discounting first and converting after would total 4,419 rather than the cart's 4,420. */
    @Test
    fun `converts into the retailer's currency before discounting`() {
        val section = produce(
            productOrderHistory = orderHistory(previousOrder()),
            promoCalculator = promoCalculator(discountBps = 1_500),
            producer = producerShowing(CurrencyUnit.CAD),
        ).section!!

        // The fake rates put USD to CAD at 1.30.
        with(section.suggestedOrders.single()) {
            assertThat(orderTotal).isEqualTo(FaireMoney(amountCents = 4_420L, currency = "CAD"))
            assertThat(msrpTotal).isEqualTo(FaireMoney(amountCents = 13_000L, currency = "CAD"))
        }
    }

    /**
     * The calculator is built over every product the request enriches and answers per product, so
     * it is useless without knowing which one this page is for.
     */
    @Test
    fun `leaves the totals alone when no product reached the promo chain`() {
        val section = produce(
            productOrderHistory = orderHistory(previousOrder()),
            promoCalculator = promoCalculator(discountBps = 1_500),
            promoProductData = setOf(),
        ).section!!

        assertThat(section.suggestedOrders.single().orderTotal!!.amountCents).isEqualTo(4_000L)
    }

    /**
     * The card shows the date on its own, with no label around it, and always carries the year so
     * two cards of the same product are never told apart by a year only one of them shows.
     */
    @Test
    fun `titles each suggested order with the date it was placed`() {
        val section = produce(orderHistory(previousOrder())).section!!

        assertThat(section.suggestedOrders.single().title)
            .isEqualTo(NoopDateFormatter().format(DateTime(2026, 6, 15, 0, 0, 0), SHORT_DATE_WITH_YEAR))
    }

    @Test
    fun `summarizes a suggested order as each ordered option and how many of it`() {
        val section = produce(orderHistory(previousOrder())).section!!

        assertThat(section.suggestedOrders.single().orderSummary)
            .isEqualTo("${summaryEntry("Red", quantity = 3)}, ${summaryEntry("Blue", quantity = 2)}")
    }

    @Test
    fun `summarizes the ordered quantity where stock has since run down`() {
        val section = produce(
            productOrderHistory = orderHistory(
                previousOrder(
                    items = listOf(
                        PreviousOrderItem(productOptionToken = redOptionToken, quantity = 12L, prepackToken = null),
                    ),
                ),
            ),
            productView = productView.copy(
                optionsByToken = mapOf(
                    redOptionToken to option(redOptionToken, "Red", wholesaleCents = 1_000, retailCents = 2_500)
                        .copy(availableUnits = 8L, minimumOrderQuantity = 6L),
                ),
            ),
        ).section!!

        with(section.suggestedOrders.single()) {
            assertThat(orderSummary).isEqualTo(summaryEntry("Red", quantity = 12))
            assertThat(optionGroups.single().options.single().quantity).isEqualTo(8)
        }
    }

    @Test
    fun `leaves previously ordered rows unreduced by the retailer's cart`() {
        val section = produce(
            productOrderHistory = orderHistory(
                previousOrder(
                    items = listOf(
                        PreviousOrderItem(productOptionToken = redOptionToken, quantity = 12L, prepackToken = null),
                    ),
                ),
            ),
            productView = productView.copy(
                optionsByToken = mapOf(
                    redOptionToken to option(redOptionToken, "Red", wholesaleCents = 1_000, retailCents = 2_500)
                        .copy(availableUnits = 8L, minimumOrderQuantity = 6L),
                ),
            ),
            retailerCartQuantities = RetailerCartQuantities(quantityByProductOptionToken = mapOf(redOptionToken to 5L)),
        ).section!!

        assertThat(section.suggestedOrders.single().optionGroups.single().options.single().quantity).isEqualTo(8)
    }

    @Test
    fun `summarizes the ordered quantity where the minimum has since been raised`() {
        val section = produce(
            productOrderHistory = orderHistory(
                previousOrder(
                    items = listOf(
                        PreviousOrderItem(productOptionToken = redOptionToken, quantity = 2L, prepackToken = null),
                    ),
                ),
            ),
            productView = productView.copy(
                optionsByToken = mapOf(
                    redOptionToken to option(redOptionToken, "Red", wholesaleCents = 1_000, retailCents = 2_500)
                        .copy(minimumOrderQuantity = 6L),
                ),
            ),
        ).section!!

        with(section.suggestedOrders.single()) {
            assertThat(orderSummary).isEqualTo(summaryEntry("Red", quantity = 2))
            assertThat(optionGroups.single().options.single().quantity).isEqualTo(6)
        }
    }

    @Test
    fun `leads the images with the ordered options' own images`() {
        val section = produce(orderHistory(previousOrder())).section!!

        assertThat(section.suggestedOrders.single().images.map { it.url })
            .containsExactly("red.jpg", "blue.jpg")
    }

    @Test
    fun `wires open-sizing style groups onto the suggested order proto`() {
        val section = produce(
            orderHistory(
                previousOrder(
                    items = listOf(
                        PreviousOrderItem(productOptionToken = redOptionToken, quantity = 6L, prepackToken = null),
                        PreviousOrderItem(productOptionToken = blueOptionToken, quantity = 6L, prepackToken = null),
                    ),
                ),
            ),
            productView = openSizingProductView(),
        ).section!!

        val groups = section.suggestedOrders.single().optionGroups
        assertThat(groups.map { it.title }).containsExactly("Red", "Blue")
        assertThat(groups.map { it.minimumOrderQuantity }).containsOnly(minimumOrderQuantityLabel(6))
        assertThat(groups[0].options.map { it.optionToken }).containsExactly(redOptionToken.id)
        assertThat(groups[1].options.map { it.optionToken }).containsExactly(blueOptionToken.id)
    }

    /**
     * A style ordered in several sizes spends an entry on each rather than being summarized once,
     * and the entries follow the size order the sheet lists its rows in rather than the order the
     * sizes happened to appear on the order.
     */
    @Test
    fun `summarizes every size an open-sizing style was ordered in, smallest first`() {
        val extraLargeToken = Token.generate<PRODUCT_OPTION>()
        val section = produce(
            productOrderHistory = orderHistory(
                previousOrder(
                    items = listOf(
                        PreviousOrderItem(productOptionToken = extraLargeToken, quantity = 4L, prepackToken = null),
                        PreviousOrderItem(productOptionToken = redOptionToken, quantity = 3L, prepackToken = null),
                    ),
                ),
            ),
            productView = productView.copy(
                optionsByToken = mapOf(
                    redOptionToken to openSizingOption(redOptionToken, "Red XS", sizeSortIndex = 0),
                    extraLargeToken to openSizingOption(extraLargeToken, "Red XL", sizeSortIndex = 1),
                ),
                openSizingMinimumOrderQuantity = 6L,
            ),
        ).section!!

        with(section.suggestedOrders.single()) {
            assertThat(optionGroups.single().title).isEqualTo("Red")
            assertThat(orderSummary)
                .isEqualTo("${summaryEntry("Red XS", quantity = 3)}, ${summaryEntry("Red XL", quantity = 4)}")
        }
    }

    /**
     * A pack has to reach the client as the one token add-to-cart expands, priced and counted as
     * whole packs rather than as the member lines the order was placed with.
     */
    @Test
    fun `emits a previously ordered prepack as a single row on its fake option`() {
        val section = produce(
            productOrderHistory = orderHistory(previousOrder(items = prepackItems())),
            productView = prepackProductView(),
        ).section!!

        val suggestedOrder = section.suggestedOrders.single()
        with(suggestedOrder) {
            assertThat(orderTotal!!.amountCents).isEqualTo(8_000L)
            assertThat(msrpTotal!!.amountCents).isEqualTo(20_000L)
        }
        val optionGroup = suggestedOrder.optionGroups.single()
        assertThat(optionGroup.minimumOrderQuantity).isEqualTo(minimumOrderQuantityLabel(1))
        with(optionGroup.options.single()) {
            assertThat(optionToken).isEqualTo(prepackOptionToken.id)
            assertThat(title).isEqualTo("1-2-1; S-L")
            assertThat(quantity).isEqualTo(2)
        }
    }

    /**
     * A product can sell one style in prepacks and another in open sizing. The pack is its own
     * row under its own style, and its members never appear as sizes in anyone else's group.
     */
    @Test
    fun `keeps a prepack row out of the open-sizing style groups`() {
        val view = openSizingProductView().copy(
            optionsByToken = openSizingProductView().optionsByToken + prepackProductView().optionsByToken,
            prepacksByToken = prepackProductView().prepacksByToken,
        )

        val section = produce(
            productOrderHistory = orderHistory(previousOrder(items = prepackItems() + previousOrder().items)),
            productView = view,
        ).section!!

        val groups = section.suggestedOrders.single().optionGroups
        assertThat(groups.map { it.minimumOrderQuantity })
            .containsExactly(minimumOrderQuantityLabel(1), minimumOrderQuantityLabel(6), minimumOrderQuantityLabel(6))
        assertThat(groups.first().options.map { it.optionToken }).containsExactly(prepackOptionToken.id)
        assertThat(groups.flatMap { it.options }.map { it.optionToken })
            .doesNotContain(smallOptionToken.id, largeOptionToken.id)
    }

    @Test
    fun `drops a suggested order whose options are all gone from the product`() {
        val output = produce(
            orderHistory(
                previousOrder(
                    items = listOf(
                        PreviousOrderItem(
                            productOptionToken = Token.generate(),
                            quantity = 1L,
                            prepackToken = null,
                        ),
                    ),
                ),
            ),
        )

        assertThat(output.section).isNull()
        assertThat(output.settingToAssign).isNull()
        assertThatMetric(SuggestedOrdersSuppressionMetric)
            .withLabels(REASON withValue NOTHING_RESOLVED, SECTION_TYPE withValue PREVIOUSLY_ORDERED)
            .hasCountOf(1)
    }

    @Test
    fun `drops only the suggested orders that resolve to nothing`() {
        val section = produce(
            orderHistory(
                previousOrder(
                    items = listOf(
                        PreviousOrderItem(
                            productOptionToken = Token.generate(),
                            quantity = 1L,
                            prepackToken = null,
                        ),
                    ),
                ),
                previousOrder(),
            ),
        ).section!!

        assertThat(section.suggestedOrders.single().optionGroups.flatMap { it.options }.map { it.optionToken })
            .containsExactly(redOptionToken.id, blueOptionToken.id)
        assertThatMetric(SuggestedOrdersSuppressionMetric)
            .withLabels(REASON withValue NOTHING_RESOLVED, SECTION_TYPE withValue PREVIOUSLY_ORDERED)
            .hasCountOf(1)
    }

    /**
     * A line the product dropped leaves no row, and the summary count and both totals are built
     * from the rows, so the order is presented as if the retailer had only bought what is left.
     */
    @Test
    fun `prices and counts only the lines of an order that still resolve`() {
        val section = produce(
            orderHistory(
                previousOrder(
                    items = listOf(
                        PreviousOrderItem(productOptionToken = redOptionToken, quantity = 3L, prepackToken = null),
                        PreviousOrderItem(
                            productOptionToken = Token.generate(),
                            quantity = 7L,
                            prepackToken = null,
                        ),
                    ),
                ),
            ),
        ).section!!

        with(section.suggestedOrders.single()) {
            assertThat(optionGroups.flatMap { it.options }.map { it.optionToken })
                .containsExactly(redOptionToken.id)
            assertThat(orderSummary).isEqualTo(summaryEntry("Red", quantity = 3))
            assertThat(orderTotal!!.amountCents).isEqualTo(3_000L)
            assertThat(msrpTotal!!.amountCents).isEqualTo(7_500L)
        }
    }

    @Test
    fun `returns no section when none of the previous order's rows can be added`() {
        val output = produce(
            orderHistory(previousOrder()),
            productView = productView.copy(
                optionsByToken = productView.optionsByToken.mapValues { it.value.copy(isPurchasable = false) },
            ),
        )

        assertThat(output.section).isNull()
        assertThat(output.settingToAssign).isNull()
        assertThatMetric(SuggestedOrdersSuppressionMetric)
            .withLabels(REASON withValue NOTHING_ORDERABLE, SECTION_TYPE withValue PREVIOUSLY_ORDERED)
            .hasCountOf(1)
    }

    @Test
    fun `drops a card whose every row is unorderable and keeps a sibling that is not`() {
        val section = produce(
            orderHistory(
                previousOrder(
                    items = listOf(
                        PreviousOrderItem(productOptionToken = redOptionToken, quantity = 3L, prepackToken = null),
                    ),
                ),
                previousOrder(
                    items = listOf(
                        PreviousOrderItem(productOptionToken = blueOptionToken, quantity = 2L, prepackToken = null),
                    ),
                ),
            ),
            productView = productView.copy(
                optionsByToken = mapOf(
                    redOptionToken to option(redOptionToken, "Red", wholesaleCents = 1_000, retailCents = 2_500)
                        .copy(isPurchasable = false),
                    blueOptionToken to option(blueOptionToken, "Blue", wholesaleCents = 500, retailCents = 1_250),
                ),
            ),
        ).section!!

        assertThat(section.suggestedOrders.single().optionGroups.flatMap { it.options }.map { it.optionToken })
            .containsExactly(blueOptionToken.id)
        assertThatMetric(SuggestedOrdersSuppressionMetric)
            .withLabels(REASON withValue NOTHING_ORDERABLE, SECTION_TYPE withValue PREVIOUSLY_ORDERED)
            .hasCountOf(1)
    }

    @Test
    fun `keeps unorderable rows on a card that still has an addable row and omits them from totals`() {
        val section = produce(
            orderHistory(previousOrder()),
            productView = productView.copy(
                optionsByToken = mapOf(
                    redOptionToken to option(redOptionToken, "Red", wholesaleCents = 1_000, retailCents = 2_500),
                    blueOptionToken to option(blueOptionToken, "Blue", wholesaleCents = 500, retailCents = 1_250)
                        .copy(isPurchasable = false),
                ),
            ),
        ).section!!

        with(section.suggestedOrders.single()) {
            assertThat(optionGroups.flatMap { it.options }.map { it.optionToken })
                .containsExactly(redOptionToken.id, blueOptionToken.id)
            assertThat(optionGroups.flatMap { it.options }.map { it.quantity }).containsExactly(3, 2)
            assertThat(orderSummary)
                .isEqualTo("${summaryEntry("Red", quantity = 3)}, ${summaryEntry("Blue", quantity = 2)}")
            assertThat(orderTotal!!.amountCents).isEqualTo(3_000L)
            assertThat(msrpTotal!!.amountCents).isEqualTo(7_500L)
        }
        assertThat(RecordedMetrics[SuggestedOrdersSuppressionMetric.name]).isNullOrEmpty()
    }

    /**
     * Neither size carries its own minimum, so nothing about either row looks unorderable on its
     * own; only the shared open-sizing minimum, evaluated per style, catches that the cart would
     * reject each one alone.
     */
    @Test
    fun `drops a card whose open-sizing style falls below its shared minimum even though no row is individually bad`() {
        val output = produce(
            orderHistory(previousOrder()),
            productView = openSizingProductView(),
        )

        assertThat(output.section).isNull()
        assertThat(output.settingToAssign).isNull()
        assertThatMetric(SuggestedOrdersSuppressionMetric)
            .withLabels(REASON withValue NOTHING_ORDERABLE, SECTION_TYPE withValue PREVIOUSLY_ORDERED)
            .hasCountOf(1)
    }

    @Test
    fun `caps the suggested orders at the configured number of previous orders`() {
        val history = orderHistory(
            previousOrder(items = redItems(quantity = 1L)),
            previousOrder(items = redItems(quantity = 2L)),
            previousOrder(items = redItems(quantity = 3L)),
        )

        val section = produce(history).section!!

        assertThat(section.suggestedOrders).hasSize(SUGGESTED_ORDERS_CAP)
        assertThat(RecordedMetrics[SuggestedOrdersSuppressionMetric.name]).isNullOrEmpty()
    }

    @Test
    fun `dedupes identical option-sets before applying the cap`() {
        val history = orderHistory(
            previousOrder(),
            previousOrder(),
            previousOrder(items = redItems(quantity = 9L)),
        )

        val section = produce(history).section!!

        assertThat(section.suggestedOrders).hasSize(SUGGESTED_ORDERS_CAP)
        assertThatMetric(SuggestedOrdersSuppressionMetric)
            .withLabels(REASON withValue IDENTICAL_OPTION_SET, SECTION_TYPE withValue PREVIOUSLY_ORDERED)
            .hasCountOf(1)
    }

    @Test
    fun `leaves the deprecated flat options list unset in favor of option groups`() {
        val section = produce(orderHistory(previousOrder())).section!!

        assertThat(section.suggestedOrders.single().options).isEmpty()
    }

    @Test
    fun `assigns on view when treatment returns a non-empty section`() {
        val output = produce(orderHistory(previousOrder()))

        assertThat(output.section).isNotNull()
        assertThat(output.settingToAssign).isEqualTo(QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715)
    }

    private fun produce(
        productOrderHistory: ProductOrderHistory?,
        productView: SuggestedOrdersProductView? = this.productView,
        retailerPosOnHand: RetailerPosOnHand? = posOnHand,
        sessionData: SessionData = this.sessionData,
        promoCalculator: BrandProductPromoPriceCalculator? = null,
        promoProductData: Set<ProductData> = this.promoProductData,
        retailerCartQuantities: RetailerCartQuantities? = null,
        producer: SuggestedOrdersSectionProducer = this.producer,
    ): SuggestedOrdersSectionOutput = producer.produces(
        sessionData = sessionData,
        productToken = Token.generate<PRODUCT>(),
        brandProductPromoPriceCalculator = promoCalculator,
        productOrderHistory = productOrderHistory,
        promoProductData = promoProductData,
        retailerCartQuantities = Result.success(retailerCartQuantities),
        retailerPosOnHand = retailerPosOnHand,
        suggestedOrdersProductView = productView,
        variantUpsellRanking = Result.success(null),
    )

    /** One size of a style sold in open sizing, named the way the catalog names its variations. */
    private fun openSizingOption(
        token: Token<PRODUCT_OPTION>,
        variationsLabel: String,
        sizeSortIndex: Int,
    ): SuggestedOrdersProductView.Listing.Option = option(
        token = token,
        displayName = variationsLabel,
        wholesaleCents = 1_000,
        retailCents = 2_500,
    ).copy(styleName = "Red", sizeSortIndex = sizeSortIndex, sellingMethod = SellingMethod.PER_STYLE_MOQ)

    /**
     * Discounts what it is handed the way the real calculator does, rather than answering a fixed
     * figure, so a total built by discounting a line or the whole order comes out different and
     * fails rather than passing on a stub.
     */
    private fun promoCalculator(discountBps: Long): BrandProductPromoPriceCalculator = mockk<BrandProductPromoPriceCalculator> {
        every { calculateProductOptionPromoPrice(any(), any(), any(), any()) } answers {
            val price = secondArg<FaireMoney>() * lastArg<Long>()
            val discounted = price - price.computeDiscountAmount(discountBps)

            ItemPromoPrice(
                discountBps = discountBps,
                discountedItemPrice = thirdArg<CurrencyUnit?>()
                    ?.let { currency -> moneyChanger.convert(discounted, currency) }
                    ?: discounted,
            )
        }
    }

    private fun openSizingProductView(): SuggestedOrdersProductView = productView.copy(
        optionsByToken = productView.optionsByToken.mapValues {
            it.value.copy(styleName = it.value.displayName, sellingMethod = SellingMethod.PER_STYLE_MOQ)
        },
        openSizingMinimumOrderQuantity = 6L,
    )

    /** One pack of two S and one L, priced by the catalog as the whole pack and as its members. */
    private fun prepackProductView(): SuggestedOrdersProductView = prepackProductView(
        smallWholesaleCents = 1_000,
        smallRetailCents = 2_500,
        largeWholesaleCents = 2_000,
        largeRetailCents = 5_000,
    )

    /** The same pack at prices whose fifteen percent falls on a half cent per member line. */
    private fun oddlyPricedPrepackProductView(): SuggestedOrdersProductView = prepackProductView(
        smallWholesaleCents = 555,
        smallRetailCents = 1_400,
        largeWholesaleCents = 1_110,
        largeRetailCents = 2_800,
    )

    private fun prepackProductView(
        smallWholesaleCents: Long,
        smallRetailCents: Long,
        largeWholesaleCents: Long,
        largeRetailCents: Long,
    ): SuggestedOrdersProductView = productView.copy(
        optionsByToken = mapOf(
            smallOptionToken to option(
                token = smallOptionToken,
                displayName = "Small",
                wholesaleCents = smallWholesaleCents,
                retailCents = smallRetailCents,
            ),
            largeOptionToken to option(
                token = largeOptionToken,
                displayName = "Large",
                wholesaleCents = largeWholesaleCents,
                retailCents = largeRetailCents,
            ),
        ),
        prepacksByToken = mapOf(
            prepackToken to SuggestedOrdersProductView.Listing.Prepack(
                token = prepackToken,
                memberQuantities = mapOf(smallOptionToken to 2L, largeOptionToken to 1L),
                displayName = "1-2-1; S-L",
                variationsLabel = "Green 1-2-1; S-L",
                styleName = "Green",
                wholesalePrice = FaireMoney(
                    amountCents = 2 * smallWholesaleCents + largeWholesaleCents,
                    currency = "USD",
                ),
                retailPrice = FaireMoney(amountCents = 2 * smallRetailCents + largeRetailCents, currency = "USD"),
                images = listOf(),
                availableUnits = null,
                minimumOrderQuantity = 1L,
                isPurchasable = true,
                preorderShippingWindow = null,
            ),
        ),
    )

    private fun prepackItems(): List<PreviousOrderItem> = listOf(
        PreviousOrderItem(productOptionToken = smallOptionToken, quantity = 4L, prepackToken = prepackToken),
        PreviousOrderItem(productOptionToken = largeOptionToken, quantity = 2L, prepackToken = prepackToken),
    )

    private fun oddlyPricedPrepackItems(): List<PreviousOrderItem> = listOf(
        PreviousOrderItem(productOptionToken = smallOptionToken, quantity = 2L, prepackToken = prepackToken),
        PreviousOrderItem(productOptionToken = largeOptionToken, quantity = 1L, prepackToken = prepackToken),
    )

    private fun minimumOrderQuantityLabel(count: Long): String =
        "pdp.suggested_orders.minimum_order_quantity:count=$count"

    private fun summaryEntry(label: String, quantity: Long): String =
        "pdp.suggested_orders.order_summary.entry:label=$label:quantity=$quantity"

    private fun orderHistory(vararg orders: PreviousOrder): ProductOrderHistory = ProductOrderHistory(orders = orders.toList())

    private fun redItems(quantity: Long): List<PreviousOrderItem> = listOf(
        PreviousOrderItem(productOptionToken = redOptionToken, quantity = quantity, prepackToken = null),
    )

    private fun previousOrder(
        brandOrderToken: Token<BRAND_ORDER> = Token.generate(),
        items: List<PreviousOrderItem> = listOf(
            PreviousOrderItem(productOptionToken = redOptionToken, quantity = 3L, prepackToken = null),
            PreviousOrderItem(productOptionToken = blueOptionToken, quantity = 2L, prepackToken = null),
        ),
    ): PreviousOrder = PreviousOrder(
        brandOrderToken = brandOrderToken,
        orderedAt = DateTime(2026, 6, 15, 0, 0, 0),
        items = items,
    )

    private fun option(
        token: Token<PRODUCT_OPTION>,
        displayName: String,
        wholesaleCents: Long,
        retailCents: Long,
        currency: String = "USD",
    ): SuggestedOrdersProductView.Listing.Option = SuggestedOrdersProductView.Listing.Option(
        token = token,
        displayName = displayName,
        variationsLabel = displayName,
        styleName = null,
        sizeSortIndex = 0,
        sellingMethod = null,
        wholesalePrice = FaireMoney(amountCents = wholesaleCents, currency = currency),
        retailPrice = FaireMoney(amountCents = retailCents, currency = currency),
        images = listOf(
            Image(
                token = Token.generate<IMAGE>().id,
                url = "${displayName.lowercase()}.jpg",
                type = Image.Type.PRODUCT,
            ),
        ),
        availableUnits = null,
        minimumOrderQuantity = null,
        caseSize = null,
        isPurchasable = true,
        isNotForIndividualSale = false,
        preorderShippingWindow = null,
    )
}
