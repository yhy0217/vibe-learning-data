package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.ORDER_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeBrandSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_SUGGESTED_ORDERS_CAP
import com.faire.pdp.producers.suggested_orders.ProductOrderHistory
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.OrderItem
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val OLDEST_ORDERED_AT = DateTime(2026, 1, 1, 0, 0, DateTimeZone.UTC)
private val MIDDLE_ORDERED_AT = DateTime(2026, 2, 1, 0, 0, DateTimeZone.UTC)
private val NEWEST_ORDERED_AT = DateTime(2026, 3, 1, 0, 0, DateTimeZone.UTC)

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductOrderHistoryProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var producer: ProductOrderHistoryProducer

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandToken: Token<BRAND>
    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var firstOptionToken: Token<PRODUCT_OPTION>
    private lateinit var secondOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        brandToken = Token.generate()
        retailerToken = Token.generate()
        productToken = Token.generate()
        firstOptionToken = Token.generate()
        secondOptionToken = Token.generate()
    }

    @Test
    fun `orders are returned newest first with their per-option line items`() {
        val olderOrder = seedOrderWithItems(
            orderedAt = OLDEST_ORDERED_AT,
            items = listOf(firstOptionToken to 3L),
        )
        val newerOrder = seedOrderWithItems(
            orderedAt = NEWEST_ORDERED_AT,
            items = listOf(firstOptionToken to 6L, secondOptionToken to 12L),
        )

        val history = produce()!!

        assertThat(history.orders.map { it.brandOrderToken }).containsExactly(newerOrder, olderOrder)
        with(history.orders.first()) {
            assertThat(orderedAt).isEqualTo(NEWEST_ORDERED_AT)
            assertThat(items.map { it.productOptionToken })
                .containsExactlyInAnyOrder(firstOptionToken, secondOptionToken)
            assertThat(items.map { it.quantity }).containsExactlyInAnyOrder(6L, 12L)
            assertThat(items.map { it.prepackToken }).containsOnlyNulls()
        }
        with(history.orders.last()) {
            assertThat(orderedAt).isEqualTo(OLDEST_ORDERED_AT)
            assertThat(items.single().productOptionToken).isEqualTo(firstOptionToken)
            assertThat(items.single().quantity).isEqualTo(3L)
        }
    }

    @Test
    fun `line items within an order are returned in order item token order`() {
        val (lowerItemToken, higherItemToken) = listOf(Token.generate<ORDER_ITEM>(), Token.generate<ORDER_ITEM>())
            .sortedBy { it.id }
        val brandOrderToken = seedOrderWithItems(orderedAt = NEWEST_ORDERED_AT, items = listOf())
        listOf(higherItemToken to secondOptionToken, lowerItemToken to firstOptionToken)
            .forEach { (orderItemToken, productOptionToken) ->
                testSetupHelper.createOrderItemEvent(
                    orderItemToken = orderItemToken,
                    retailerToken = retailerToken,
                    brandToken = brandToken,
                    brandOrderToken = brandOrderToken,
                    productToken = productToken,
                    productOptionToken = productOptionToken,
                    quantity = 1L,
                    state = OrderItem.State.WAITING_ON_ORDER,
                    type = OrderItem.Type.PRODUCT,
                )
            }

        val history = produce()!!

        assertThat(history.orders.single().items.map { it.productOptionToken })
            .containsExactly(firstOptionToken, secondOptionToken)
    }

    @Test
    fun `items ordered as one prepack share its prepack token`() {
        val prepackToken = Token.generate<PREPACK>()
        seedOrderWithItems(
            orderedAt = NEWEST_ORDERED_AT,
            items = listOf(firstOptionToken to 6L, secondOptionToken to 6L),
            prepackToken = prepackToken,
        )

        val history = produce()!!

        assertThat(history.orders.single().items.map { it.prepackToken })
            .containsExactly(prepackToken, prepackToken)
    }

    @Test
    fun `canceled line items are excluded`() {
        seedOrderWithItems(
            orderedAt = NEWEST_ORDERED_AT,
            items = listOf(firstOptionToken to 3L),
            canceledItems = listOf(secondOptionToken to 9L),
        )

        val history = produce()!!

        assertThat(history.orders.single().items.single().productOptionToken).isEqualTo(firstOptionToken)
    }

    @Test
    fun `orders whose only line item is canceled are excluded entirely`() {
        seedOrderWithItems(
            orderedAt = NEWEST_ORDERED_AT,
            items = listOf(),
            canceledItems = listOf(firstOptionToken to 9L),
        )

        assertThat(produce()).isNull()
    }

    @Test
    fun `canceled brand orders are excluded`() {
        val liveOrder = seedOrderWithItems(
            orderedAt = OLDEST_ORDERED_AT,
            items = listOf(firstOptionToken to 3L),
        )
        seedOrderWithItems(
            orderedAt = NEWEST_ORDERED_AT,
            items = listOf(firstOptionToken to 9L),
            state = BrandOrder.State.CANCELED,
        )

        val history = produce()!!

        assertThat(history.orders.map { it.brandOrderToken }).containsExactly(liveOrder)
    }

    @Test
    fun `tester line items are excluded`() {
        seedOrderWithItems(
            orderedAt = NEWEST_ORDERED_AT,
            items = listOf(firstOptionToken to 3L),
            testerItems = listOf(secondOptionToken to 1L),
        )

        val history = produce()!!

        assertThat(history.orders.single().items.single().productOptionToken).isEqualTo(firstOptionToken)
    }

    @Test
    fun `another retailer's orders are excluded`() {
        val otherRetailerToken = Token.generate<RETAILER>()
        val ownOrder = seedOrderWithItems(
            orderedAt = OLDEST_ORDERED_AT,
            items = listOf(firstOptionToken to 3L),
        )
        seedOrderWithItems(
            orderedAt = NEWEST_ORDERED_AT,
            items = listOf(firstOptionToken to 9L),
            retailerToken = otherRetailerToken,
        )

        val history = produce()!!

        assertThat(history.orders.map { it.brandOrderToken }).containsExactly(ownOrder)
    }

    @Test
    fun `orders of another product are excluded`() {
        val ownOrder = seedOrderWithItems(
            orderedAt = OLDEST_ORDERED_AT,
            items = listOf(firstOptionToken to 3L),
        )
        seedOrderWithItems(
            orderedAt = NEWEST_ORDERED_AT,
            items = listOf(secondOptionToken to 9L),
            productToken = Token.generate(),
        )

        val history = produce()!!

        assertThat(history.orders.map { it.brandOrderToken }).containsExactly(ownOrder)
    }

    @Test
    fun `only the newest orders up to twice the configured cap are returned`() {
        settingsMutator.writeSingleValue(QUICK_ADD_PREVIOUS_QUANTITIES_SUGGESTED_ORDERS_CAP, 1)
        seedOrderWithItems(orderedAt = OLDEST_ORDERED_AT, items = listOf(firstOptionToken to 3L))
        val middleOrder = seedOrderWithItems(
            orderedAt = MIDDLE_ORDERED_AT,
            items = listOf(firstOptionToken to 6L),
        )
        val newestOrder = seedOrderWithItems(
            orderedAt = NEWEST_ORDERED_AT,
            items = listOf(firstOptionToken to 9L),
        )

        val history = produce()!!

        assertThat(history.orders.map { it.brandOrderToken }).containsExactly(newestOrder, middleOrder)
    }

    @Test
    fun `the cap counts brand orders, not line items`() {
        settingsMutator.writeSingleValue(QUICK_ADD_PREVIOUS_QUANTITIES_SUGGESTED_ORDERS_CAP, 1)
        val newestOrder = seedOrderWithItems(
            orderedAt = NEWEST_ORDERED_AT,
            items = listOf(firstOptionToken to 1L, secondOptionToken to 2L, Token.generate<PRODUCT_OPTION>() to 3L),
        )
        val middleOrder = seedOrderWithItems(orderedAt = MIDDLE_ORDERED_AT, items = listOf(firstOptionToken to 6L))
        seedOrderWithItems(orderedAt = OLDEST_ORDERED_AT, items = listOf(firstOptionToken to 9L))

        val history = produce()!!

        assertThat(history.orders.map { it.brandOrderToken }).containsExactly(newestOrder, middleOrder)
        assertThat(history.orders.first().items).hasSize(3)
    }

    @Test
    fun `no history is emitted when the retailer has never ordered the product`() {
        assertThat(produce()).isNull()
    }

    @Test
    fun `no history is emitted when the data-loading toggle is off`() {
        settingsMutator.writeSingleValue(QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727, false)
        seedOrderWithItems(orderedAt = NEWEST_ORDERED_AT, items = listOf(firstOptionToken to 3L))

        assertThat(produce()).isNull()
    }

    @Test
    fun `no history is emitted without a retailer session`() {
        seedOrderWithItems(orderedAt = NEWEST_ORDERED_AT, items = listOf(firstOptionToken to 3L))

        assertThat(produce(sessionData = FakeBrandSessionData(brandToken = brandToken))).isNull()
    }

    private fun produce(
        sessionData: SessionData = FakeRetailerSessionData(retailerToken = retailerToken),
    ): ProductOrderHistory? = producer.produces(productToken = productToken, sessionData = sessionData)

    private fun seedOrderWithItems(
        orderedAt: DateTime,
        items: List<Pair<Token<PRODUCT_OPTION>, Long>>,
        canceledItems: List<Pair<Token<PRODUCT_OPTION>, Long>> = listOf(),
        testerItems: List<Pair<Token<PRODUCT_OPTION>, Long>> = listOf(),
        state: BrandOrder.State = BrandOrder.State.PROCESSING,
        retailerToken: Token<RETAILER> = this.retailerToken,
        productToken: Token<PRODUCT> = this.productToken,
        prepackToken: Token<PREPACK>? = null,
    ): Token<BRAND_ORDER> {
        val brandOrderToken = testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = state,
            createdAt = orderedAt,
        ).token
        seedItems(retailerToken, brandOrderToken, productToken, items, prepackToken = prepackToken)
        seedItems(retailerToken, brandOrderToken, productToken, canceledItems, state = OrderItem.State.CANCELED)
        seedItems(retailerToken, brandOrderToken, productToken, testerItems, type = OrderItem.Type.TESTER)
        return brandOrderToken
    }

    private fun seedItems(
        retailerToken: Token<RETAILER>,
        brandOrderToken: Token<BRAND_ORDER>,
        productToken: Token<PRODUCT>,
        items: List<Pair<Token<PRODUCT_OPTION>, Long>>,
        state: OrderItem.State = OrderItem.State.WAITING_ON_ORDER,
        type: OrderItem.Type = OrderItem.Type.PRODUCT,
        prepackToken: Token<PREPACK>? = null,
    ) {
        for ((productOptionToken, quantity) in items) {
            testSetupHelper.createOrderItemEvent(
                retailerToken = retailerToken,
                brandToken = brandToken,
                brandOrderToken = brandOrderToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                quantity = quantity,
                state = state,
                type = type,
                productCollectionToken = prepackToken,
            )
        }
    }
}
