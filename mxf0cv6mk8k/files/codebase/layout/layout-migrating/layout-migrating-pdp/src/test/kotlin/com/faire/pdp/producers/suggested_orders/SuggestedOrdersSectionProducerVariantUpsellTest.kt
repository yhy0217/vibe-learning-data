package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.RecordedMetrics
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.FakeUserSessionCurrencyProvider
import com.faire.localization.NoopDateFormatter
import com.faire.localization.NoopStringTranslator
import com.faire.money.FakeMoneyChanger
import com.faire.pdp.PdpSetting.PDP_VARIANT_ON_PDP_UPSELLS_261020
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_SUGGESTED_ORDERS_CAP
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715
import com.faire.pdp.producers.suggested_orders.ProductOrderHistory.PreviousOrder
import com.faire.pdp.producers.suggested_orders.ProductOrderHistory.PreviousOrderItem
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSectionOutput.VariantUpsellEligibility
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSuppression.PRODUCT_CUSTOMIZABLE
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSuppression.TOO_FEW_FOR_SALE
import com.faire.pdp.producers.suggested_orders.VariantUpsellRanking.RankedOption
import com.faire.pdp.producers.suggested_orders.VariantUpsellRanking.RankedStyle
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrdersSectionMetric
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrdersSuppressionMetric
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrdersSuppressionMetric.Labels.REASON
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrdersSuppressionMetric.Labels.SECTION_TYPE
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product.SellingMethod.PER_STYLE_MOQ
import com.faire.proto.data.SuggestedOrdersSectionTypeEnum.SuggestedOrdersSectionType.PREVIOUSLY_ORDERED
import com.faire.proto.data.SuggestedOrdersSectionTypeEnum.SuggestedOrdersSectionType.VARIANT_UPSELL
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class SuggestedOrdersSectionProducerVariantUpsellTest {
    private val settings = mockk<Settings>()

    private val producer = SuggestedOrdersSectionProducer(
        dateFormatter = NoopDateFormatter(),
        moneyChanger = FakeMoneyChanger(),
        settings = settings,
        stringTranslator = NoopStringTranslator(),
        suggestedOrderSummaryFormatter = SuggestedOrderSummaryFormatter(NoopStringTranslator()),
        userSessionCurrencyProvider = FakeUserSessionCurrencyProvider(CurrencyUnit.USD),
    )

    private val sessionData = FakeRetailerSessionData(retailerToken = Token.generate())
    private val productToken = Token.generate<PRODUCT>()
    private val redOptionToken = Token.generate<PRODUCT_OPTION>()
    private val blueOptionToken = Token.generate<PRODUCT_OPTION>()

    private val productView = SuggestedOrdersProductView(
        optionsByToken = mapOf(
            redOptionToken to option(token = redOptionToken, displayName = "Red", wholesaleCents = 1_000),
            blueOptionToken to option(token = blueOptionToken, displayName = "Blue", wholesaleCents = 500),
        ),
        prepacksByToken = mapOf(),
        productName = "Product",
        productImages = listOf(),
        openSizingMinimumOrderQuantity = null,
        productMinimumOrderQuantity = null,
        allowsSalesWhenOutOfStock = false,
        hasCustomizations = false,
    )

    @BeforeEach
    fun setUp() {
        RecordedMetrics.clear()
        every { settings.get(sessionData, QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727) } returns true
        every { settings.get(sessionData, QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715) } returns true
        every { settings.get(QUICK_ADD_PREVIOUS_QUANTITIES_SUGGESTED_ORDERS_CAP) } returns 2
        every { settings.get(sessionData, PDP_VARIANT_ON_PDP_UPSELLS_261020) } returns true
    }

    @Test
    fun `builds a variant upsell section for a retailer in treatment who has never ordered the product`() {
        val output = produce(variantUpsellRanking = Result.success(colorRanking()))

        assertThat(output.settingToAssign).isEqualTo(PDP_VARIANT_ON_PDP_UPSELLS_261020)
        val section = output.section!!
        with(section) {
            assertThat(title).isEqualTo("pdp.suggested_orders.variant_upsell.section_title")
            assertThat(sectionType).isEqualTo(VARIANT_UPSELL)
        }
        with(section.suggestedOrders.single()) {
            assertThat(title).isNull()
            assertThat(optionGroups.single().title).isEqualTo("pdp.suggested_orders.variant_upsell.section_title")
            assertThat(optionGroups.single().options.map { it.optionToken to it.quantity })
                .containsExactly(redOptionToken.id to 1, blueOptionToken.id to 1)
            assertThat(orderTotal!!.amountCents).isEqualTo(1_500L)
        }
        assertThatMetric(SuggestedOrdersSectionMetric)
            .withLabels(SuggestedOrdersSectionMetric.Labels.SECTION_TYPE withValue VARIANT_UPSELL)
            .hasCountOf(1)
    }

    @Test
    fun `marks the variant upsell as eligible and shown for a retailer in treatment`() {
        val output = produce(variantUpsellRanking = Result.success(colorRanking()))

        assertThat(output.variantUpsellEligibility)
            .isEqualTo(VariantUpsellEligibility(productToken = productToken, isShown = true))
    }

    @Test
    fun `returns no section when the ranking read fails`() {
        val output = produce(variantUpsellRanking = Result.failure(IllegalStateException("timed out")))

        assertThat(output).isEqualTo(SuggestedOrdersSectionOutput.NONE)
    }

    @Test
    fun `returns no section when the retailer's cart holds the remaining stock of a suggested color`() {
        val redInLowStock = productView.copy(
            optionsByToken = productView.optionsByToken.mapValues { (token, listing) ->
                if (token == redOptionToken) listing.copy(availableUnits = 2L) else listing
            },
        )

        val output = produce(
            productView = redInLowStock,
            variantUpsellRanking = Result.success(colorRanking()),
            retailerCartQuantities = Result.success(
                RetailerCartQuantities(quantityByProductOptionToken = mapOf(redOptionToken to 2L)),
            ),
        )

        assertThat(output).isEqualTo(SuggestedOrdersSectionOutput.NONE)
        assertThatMetric(SuggestedOrdersSuppressionMetric)
            .withLabels(REASON withValue TOO_FEW_FOR_SALE, SECTION_TYPE withValue VARIANT_UPSELL)
            .hasCountOf(1)
    }

    @Test
    fun `builds the variant upsell section without the retailer's cart when the cart read fails`() {
        val output = produce(
            variantUpsellRanking = Result.success(colorRanking()),
            retailerCartQuantities = Result.failure(IllegalStateException("timed out")),
        )

        assertThat(output.section!!.suggestedOrders.single().optionGroups.single().options.map { it.optionToken })
            .containsExactly(redOptionToken.id, blueOptionToken.id)
    }

    @Test
    fun `assigns the experiment without a section for a retailer in control`() {
        every { settings.get(sessionData, PDP_VARIANT_ON_PDP_UPSELLS_261020) } returns false

        val output = produce(variantUpsellRanking = Result.success(colorRanking()))

        assertThat(output.section).isNull()
        assertThat(output.settingToAssign).isEqualTo(PDP_VARIANT_ON_PDP_UPSELLS_261020)
        assertThatMetric(SuggestedOrdersSectionMetric).withAnyLabels().recordedNoMetrics()
        assertThat(output.variantUpsellEligibility)
            .isEqualTo(VariantUpsellEligibility(productToken = productToken, isShown = false))
    }

    @Test
    fun `builds the previously ordered section for a retailer who has ordered the product`() {
        val previousOrder = PreviousOrder(
            brandOrderToken = Token.generate<BRAND_ORDER>(),
            orderedAt = DateTime(2026, 6, 15, 0, 0, 0),
            items = listOf(PreviousOrderItem(productOptionToken = redOptionToken, quantity = 3L, prepackToken = null)),
        )

        val output = produce(
            productOrderHistory = ProductOrderHistory(orders = listOf(previousOrder)),
            variantUpsellRanking = Result.success(colorRanking()),
        )

        assertThat(output.section!!.sectionType).isEqualTo(PREVIOUSLY_ORDERED)
        assertThat(output.variantUpsellEligibility).isNull()
        assertThatMetric(SuggestedOrdersSectionMetric)
            .withLabels(SuggestedOrdersSectionMetric.Labels.SECTION_TYPE withValue PREVIOUSLY_ORDERED)
            .hasCountOf(1)
    }

    @Test
    fun `hides the variant upsell section when an open sizing color cannot meet its style minimum`() {
        val openSizingView = productView.copy(
            optionsByToken = productView.optionsByToken.mapValues { (token, listing) ->
                listing.copy(
                    styleName = listing.displayName,
                    sellingMethod = PER_STYLE_MOQ,
                    availableUnits = if (token == redOptionToken) 2L else null,
                )
            },
            openSizingMinimumOrderQuantity = 6L,
        )

        val output = produce(
            productView = openSizingView,
            variantUpsellRanking = Result.success(colorRanking(sizeCount = 1)),
        )

        assertThat(output).isEqualTo(SuggestedOrdersSectionOutput.NONE)
        assertThatMetric(SuggestedOrdersSuppressionMetric)
            .withLabels(REASON withValue TOO_FEW_FOR_SALE, SECTION_TYPE withValue VARIANT_UPSELL)
            .hasCountOf(1)
    }

    @Test
    fun `marks no variant upsell eligibility when the product has customizations`() {
        val output = produce(
            productView = productView.copy(hasCustomizations = true),
            variantUpsellRanking = Result.success(colorRanking()),
        )

        assertThat(output.variantUpsellEligibility).isNull()
    }

    @Test
    fun `records PRODUCT_CUSTOMIZABLE for a customizable product`() {
        val output = produce(
            productView = productView.copy(hasCustomizations = true),
            variantUpsellRanking = Result.success(colorRanking()),
        )

        assertThat(output.section).isNull()
        assertThatMetric(SuggestedOrdersSuppressionMetric)
            .withLabels(REASON withValue PRODUCT_CUSTOMIZABLE, SECTION_TYPE withValue VARIANT_UPSELL)
            .hasCountOf(1)
    }

    @Test
    fun `records TOO_FEW_FOR_SALE rather than PRODUCT_CUSTOMIZABLE when a customizable product has too few options`() {
        val customizableView = productView.copy(
            optionsByToken = productView.optionsByToken.mapValues { (token, listing) ->
                listing.copy(isPurchasable = token != blueOptionToken)
            },
            hasCustomizations = true,
        )

        val output = produce(
            productView = customizableView,
            variantUpsellRanking = Result.success(colorRanking()),
        )

        assertThat(output.section).isNull()
        assertThatMetric(SuggestedOrdersSuppressionMetric)
            .withLabels(REASON withValue TOO_FEW_FOR_SALE, SECTION_TYPE withValue VARIANT_UPSELL)
            .hasCountOf(1)
        assertThatMetric(SuggestedOrdersSuppressionMetric)
            .withLabels(REASON withValue PRODUCT_CUSTOMIZABLE, SECTION_TYPE withValue VARIANT_UPSELL)
            .recordedNoMetrics()
    }

    @Test
    fun `shows only the suggested sizes of an apparel upsell`() {
        val redSmall = Token.generate<PRODUCT_OPTION>()
        val redLarge = Token.generate<PRODUCT_OPTION>()
        val blueSmall = Token.generate<PRODUCT_OPTION>()
        val blueLarge = Token.generate<PRODUCT_OPTION>()
        val apparelView = productView.copy(
            optionsByToken = mapOf(
                redSmall to sizedOption(token = redSmall, styleName = "Red", sizeSortIndex = 0),
                redLarge to sizedOption(token = redLarge, styleName = "Red", sizeSortIndex = 1),
                blueSmall to sizedOption(token = blueSmall, styleName = "Blue", sizeSortIndex = 0),
                blueLarge to sizedOption(token = blueLarge, styleName = "Blue", sizeSortIndex = 1),
            ),
        )
        val ranking = VariantUpsellRanking(
            sizeCount = 1,
            showAllSizes = true,
            styles = listOf(
                RankedStyle(score = 9L, options = listOf(RankedOption(token = redSmall, score = 9L))),
                RankedStyle(score = 5L, options = listOf(RankedOption(token = blueSmall, score = 5L))),
            ),
        )

        val output = produce(productView = apparelView, variantUpsellRanking = Result.success(ranking))

        val options = output.section!!.suggestedOrders.single().optionGroups.flatMap { it.options }
        assertThat(options.map { it.optionToken to it.quantity }).containsExactly(
            redSmall.id to 2,
            blueSmall.id to 2,
        )
    }

    private fun produce(
        productOrderHistory: ProductOrderHistory? = null,
        productView: SuggestedOrdersProductView = this.productView,
        variantUpsellRanking: Result<VariantUpsellRanking?>,
        retailerCartQuantities: Result<RetailerCartQuantities?> = Result.success(null),
    ): SuggestedOrdersSectionOutput {
        return producer.produces(
            sessionData = sessionData,
            productToken = productToken,
            brandProductPromoPriceCalculator = null,
            productOrderHistory = productOrderHistory,
            promoProductData = setOf(),
            retailerCartQuantities = retailerCartQuantities,
            retailerPosOnHand = null,
            suggestedOrdersProductView = productView,
            variantUpsellRanking = variantUpsellRanking,
        )
    }

    private fun colorRanking(sizeCount: Int? = null): VariantUpsellRanking {
        return VariantUpsellRanking(
            sizeCount = sizeCount,
            showAllSizes = false,
            styles = listOf(
                RankedStyle(score = 9L, options = listOf(RankedOption(token = redOptionToken, score = 9L))),
                RankedStyle(score = 5L, options = listOf(RankedOption(token = blueOptionToken, score = 5L))),
            ),
        )
    }

    private fun sizedOption(
        token: Token<PRODUCT_OPTION>,
        styleName: String,
        sizeSortIndex: Int,
    ): SuggestedOrdersProductView.Listing.Option {
        return option(
            token = token,
            displayName = styleName,
            wholesaleCents = 1_000,
        ).copy(styleName = styleName, sizeSortIndex = sizeSortIndex, minimumOrderQuantity = 2L)
    }

    private fun option(
        token: Token<PRODUCT_OPTION>,
        displayName: String,
        wholesaleCents: Long,
    ): SuggestedOrdersProductView.Listing.Option {
        return SuggestedOrdersProductView.Listing.Option(
            token = token,
            displayName = displayName,
            variationsLabel = displayName,
            styleName = null,
            sizeSortIndex = 0,
            sellingMethod = null,
            wholesalePrice = FaireMoney(amountCents = wholesaleCents, currency = "USD"),
            retailPrice = null,
            images = listOf(),
            availableUnits = null,
            minimumOrderQuantity = null,
            caseSize = null,
            isPurchasable = true,
            isNotForIndividualSale = false,
            preorderShippingWindow = null,
        )
    }
}
