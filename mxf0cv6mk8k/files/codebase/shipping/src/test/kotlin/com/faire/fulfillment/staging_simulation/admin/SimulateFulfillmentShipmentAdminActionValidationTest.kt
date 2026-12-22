package com.faire.fulfillment.staging_simulation.admin

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.data.FaireMoney
import com.faire.shipping.proto.FulfillmentItem
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import com.faire.shipping.proto.SimulateFulfillmentShipmentDeliveredRequest
import com.faire.shipping.proto.SimulateFulfillmentShipmentShippedRequest
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val EXTERNAL_SHIPMENT_ID = "sim-shipment"

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class SimulateFulfillmentShipmentAdminActionValidationTest {
    private val env = FakeEnv()
    private val clock = TestClock()
    private val action = SimulateFulfillmentShipmentAdminAction(
        transactor = mockk(relaxed = true),
        wireAdapter = mockk(relaxed = true),
        fulfillmentShipmentEventsService = mockk(relaxed = true),
        shipbobFulfillmentShipmentCreator = mockk(relaxed = true),
        jobLocker = mockk(relaxed = true),
        clock = clock,
        env = env,
    )

    @Test
    fun `simulateShipped rejects duplicate items`() {
        val fulfillmentRequestToken = Token.generate<FULFILLMENT_REQUEST>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        assertThatThrownBy {
            action.simulateShipped(
                SimulateFulfillmentShipmentShippedRequest(
                    fulfillmentRequestToken = fulfillmentRequestToken.id,
                    fulfillmentRequestItems = listOf(
                        FulfillmentItem(
                            productOptionToken = productOptionToken.id,
                            quantity = 1,
                            itemType = FulfillmentRequestItemType.REGULAR,
                        ),
                        FulfillmentItem(
                            productOptionToken = productOptionToken.id,
                            quantity = 2,
                            itemType = FulfillmentRequestItemType.REGULAR,
                        ),
                    ),
                ),
            )
        }.isBadRequest("Each productOptionToken and itemType may only appear once")
    }

    @Test
    fun `simulateShipped rejects a non-positive quantity`() {
        assertThatThrownBy {
            action.simulateShipped(shippedRequest(item = shippedItem().copy(quantity = 0)))
        }.isBadRequest("quantity must be positive")
    }

    @Test
    fun `simulateShipped rejects a missing or unknown item type`() {
        assertThatThrownBy {
            action.simulateShipped(shippedRequest(item = shippedItem().copy(itemType = null)))
        }.isBadRequest("itemType is required")
        assertThatThrownBy {
            action.simulateShipped(
                shippedRequest(
                    item = shippedItem().copy(itemType = FulfillmentRequestItemType.FULFILLMENT_REQUEST_ITEM_TYPE_UNKNOWN),
                ),
            )
        }.isBadRequest("itemType is required")
    }

    @Test
    fun `simulateShipped rejects a negative fulfillment cost`() {
        assertThatThrownBy {
            action.simulateShipped(shippedRequest(FaireMoney(amountCents = -1, currency = "USD")))
        }.isBadRequest("fulfillmentCost must not be negative")
    }

    @Test
    fun `simulateShipped rejects an invalid fulfillment cost currency`() {
        assertThatThrownBy {
            action.simulateShipped(shippedRequest(FaireMoney(amountCents = 100, currency = "XYZ")))
        }.isBadRequest("fulfillmentCost.currency is not a valid currency: XYZ")
    }

    @Test
    fun `simulateDelivered rejects a delivery date in the future`() {
        assertThatThrownBy {
            action.simulateDelivered(
                SimulateFulfillmentShipmentDeliveredRequest(
                    fulfillmentRequestToken = Token.generate<FULFILLMENT_REQUEST>().id,
                    externalShipmentId = EXTERNAL_SHIPMENT_ID,
                    deliveredAt = clock.currentDateTime().plusMinutes(1).millis,
                ),
            )
        }.isBadRequest("deliveredAt must not be in the future")
    }

    @Test
    fun `rejects production`() {
        val fulfillmentRequestToken = Token.generate<FULFILLMENT_REQUEST>()

        env.of(Env.PRODUCTION) {
            assertThatThrownBy {
                action.listShipments(Token.generate<FULFILLMENT_ORDER>())
            }.isForbidden("This endpoint is not available in production")
            assertThatThrownBy {
                action.simulateShipped(
                    SimulateFulfillmentShipmentShippedRequest(
                        fulfillmentRequestToken = fulfillmentRequestToken.id,
                        fulfillmentRequestItems = listOf(
                            FulfillmentItem(productOptionToken = Token.generate<PRODUCT_OPTION>().id, quantity = 1),
                        ),
                    ),
                )
            }.isForbidden("This endpoint is not available in production")
            assertThatThrownBy {
                action.simulateDelivered(
                    SimulateFulfillmentShipmentDeliveredRequest(
                        fulfillmentRequestToken = fulfillmentRequestToken.id,
                        externalShipmentId = EXTERNAL_SHIPMENT_ID,
                    ),
                )
            }.isForbidden("This endpoint is not available in production")
        }
    }

    private fun shippedRequest(
        fulfillmentCost: FaireMoney? = null,
        item: FulfillmentItem = shippedItem(),
    ): SimulateFulfillmentShipmentShippedRequest {
        return SimulateFulfillmentShipmentShippedRequest(
            fulfillmentRequestToken = Token.generate<FULFILLMENT_REQUEST>().id,
            fulfillmentCost = fulfillmentCost,
            fulfillmentRequestItems = listOf(item),
        )
    }

    private fun shippedItem(): FulfillmentItem {
        return FulfillmentItem(
            productOptionToken = Token.generate<PRODUCT_OPTION>().id,
            quantity = 1,
            itemType = FulfillmentRequestItemType.REGULAR,
        )
    }
}
