package com.faire.carts.cart_markdown

import com.faire.carts.TestCartsAppModule
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.comms_planner.braze.eventsender.SendBrazeEventRequest
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.data.FaireMoney
import com.faire.vendor.braze.BrazeEventName
import com.faire.vendor.braze.BrazeEventProperties
import com.faire.vendor.braze.client_data.CartItemPriceDropData
import com.faire.vendor.braze.client_data.CartItemPriceDropItem
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_MARKETING)
internal class CartItemPriceDropBrazeEventSenderTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var sender: CartItemPriceDropBrazeEventSender

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var gson: Gson

    @Test
    fun `sends the brand name and every dropped item with its option, cart-add price and formatted savings`() {
        val retailer = retailerUserTesterFactory.create()
        val mug = CartItemPriceDropEventItem(
            productToken = Token.generate<PRODUCT>(),
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            cartAddPrice = FaireMoney(amountCents = 6_000, currency = "EUR"),
            savings = usd(1_000),
        )
        val bowl = CartItemPriceDropEventItem(
            productToken = Token.generate<PRODUCT>(),
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            cartAddPrice = usd(3_000),
            savings = usd(1_150),
        )

        val events = sendAndListEvents(
            CartItemPriceDropEventParameters(
                retailerToken = retailer.retailerToken,
                brandName = "Acme Goods",
                items = listOf(mug, bowl),
            ),
        )

        assertThat(events.map { it.userToken }).containsExactly(retailer.userToken)
        assertThat(events.single().properties().cartItemPriceDropData).isEqualTo(
            CartItemPriceDropData(
                brandName = "Acme Goods",
                items = listOf(
                    CartItemPriceDropItem(
                        productToken = mug.productToken.id,
                        productOptionToken = mug.productOptionToken.id,
                        cartAddPriceCents = 6_000,
                        cartAddPriceCurrency = "EUR",
                        formattedSavings = "$10.00",
                    ),
                    CartItemPriceDropItem(
                        productToken = bowl.productToken.id,
                        productOptionToken = bowl.productOptionToken.id,
                        cartAddPriceCents = 3_000,
                        cartAddPriceCurrency = "USD",
                        formattedSavings = "$11.50",
                    ),
                ),
            ),
        )
    }

    @Test
    fun `skips the event when there are no dropped items`() {
        val retailer = retailerUserTesterFactory.create()

        val events = sendAndListEvents(
            CartItemPriceDropEventParameters(
                retailerToken = retailer.retailerToken,
                brandName = "Acme Goods",
                items = listOf(),
            ),
        )

        assertThat(events).isEmpty()
    }

    private fun sendAndListEvents(parameters: CartItemPriceDropEventParameters): List<SendBrazeEventRequest> {
        jobPublisher.runJobs(true)
        sender.compileAndSendForRetailer(parameters.retailerToken, parameters)
        return eventBus.listPublishedEvents<SendBrazeEventRequest>()
            .filter { it.eventName == BrazeEventName.CART_ITEM_PRICE_DROP }
    }

    private fun usd(amountCents: Long): FaireMoney = FaireMoney(amountCents = amountCents, currency = "USD")

    private fun SendBrazeEventRequest.properties(): BrazeEventProperties =
        gson.fromJson(propertiesJson, BrazeEventProperties::class.java)
}
