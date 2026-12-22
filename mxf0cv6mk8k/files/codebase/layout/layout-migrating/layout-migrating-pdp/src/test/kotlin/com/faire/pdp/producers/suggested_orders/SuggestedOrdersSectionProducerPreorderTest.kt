package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.FakeUserSessionCurrencyProvider
import com.faire.localization.NoopDateFormatter
import com.faire.localization.NoopStringTranslator
import com.faire.money.FakeMoneyChanger
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_SUGGESTED_ORDERS_CAP
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715
import com.faire.pdp.producers.suggested_orders.ProductOrderHistory.PreviousOrder
import com.faire.pdp.producers.suggested_orders.ProductOrderHistory.PreviousOrderItem
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersProductView.Listing
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.SuggestedOrderOption
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class SuggestedOrdersSectionProducerPreorderTest {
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
    private val redOptionToken = Token.generate<PRODUCT_OPTION>()
    private val blueOptionToken = Token.generate<PRODUCT_OPTION>()

    @BeforeEach
    fun setUp() {
        every { settings.get(sessionData, QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727) } returns true
        every { settings.get(sessionData, QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715) } returns true
        every { settings.get(QUICK_ADD_PREVIOUS_QUANTITIES_SUGGESTED_ORDERS_CAP) } returns 1
    }

    @Test
    fun `writes the preorder line only on rows sold as a preorder`() {
        val options = produce(redWindow = ShippingWindow(start = DateTime(2026, 9, 10, 0, 0), durationDays = 5))

        assertThat(options.associate { it.optionToken to it.preorderText }).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                redOptionToken.id to preorderLine(DateTime(2026, 9, 10, 0, 0), DateTime(2026, 9, 15, 0, 0)),
                blueOptionToken.id to null,
            ),
        )
    }

    @Test
    fun `writes the preorder line on a preorder row that cannot be added right now`() {
        val options = produce(
            redWindow = ShippingWindow(start = DateTime(2026, 9, 10, 0, 0), durationDays = 5),
            redIsPurchasable = false,
        )

        assertThat(options.redPreorderText())
            .isEqualTo(preorderLine(DateTime(2026, 9, 10, 0, 0), DateTime(2026, 9, 15, 0, 0)))
    }

    private fun List<SuggestedOrderOption>.redPreorderText(): String? =
        single { it.optionToken == redOptionToken.id }.preorderText

    private fun preorderLine(start: DateTime, end: DateTime): String =
        "pdp.suggested_orders.preorder_ships:date=${NoopDateFormatter().formatDateRange(start, end)}"

    private fun produce(redWindow: ShippingWindow, redIsPurchasable: Boolean = true): List<SuggestedOrderOption> =
        producer.produces(
            sessionData = sessionData,
            productToken = Token.generate<PRODUCT>(),
            brandProductPromoPriceCalculator = null,
            productOrderHistory = ProductOrderHistory(
                orders = listOf(
                    PreviousOrder(
                        brandOrderToken = Token.generate(),
                        orderedAt = DateTime(2026, 6, 15, 0, 0),
                        items = listOf(
                            PreviousOrderItem(productOptionToken = redOptionToken, quantity = 3L, prepackToken = null),
                            PreviousOrderItem(productOptionToken = blueOptionToken, quantity = 2L, prepackToken = null),
                        ),
                    ),
                ),
            ),
            promoProductData = setOf(),
            retailerCartQuantities = Result.success(null),
            retailerPosOnHand = null,
            suggestedOrdersProductView = SuggestedOrdersProductView(
                optionsByToken = mapOf(
                    redOptionToken to option(redOptionToken, redWindow).copy(isPurchasable = redIsPurchasable),
                    blueOptionToken to option(blueOptionToken, preorderShippingWindow = null),
                ),
                prepacksByToken = mapOf(),
                productName = "Product",
                productImages = listOf(),
                openSizingMinimumOrderQuantity = null,
                productMinimumOrderQuantity = null,
                allowsSalesWhenOutOfStock = false,
                hasCustomizations = false,
            ),
            variantUpsellRanking = Result.success(null),
        ).section!!.suggestedOrders.single().optionGroups.flatMap { it.options }

    private fun option(token: Token<PRODUCT_OPTION>, preorderShippingWindow: ShippingWindow?): Listing.Option = Listing.Option(
        token = token,
        displayName = token.id,
        variationsLabel = token.id,
        styleName = null,
        sizeSortIndex = 0,
        sellingMethod = null,
        wholesalePrice = FaireMoney(amountCents = 1_000L, currency = "USD"),
        retailPrice = FaireMoney(amountCents = 2_000L, currency = "USD"),
        images = listOf(),
        availableUnits = null,
        minimumOrderQuantity = null,
        caseSize = null,
        isPurchasable = true,
        isNotForIndividualSale = false,
        preorderShippingWindow = preorderShippingWindow,
    )
}
