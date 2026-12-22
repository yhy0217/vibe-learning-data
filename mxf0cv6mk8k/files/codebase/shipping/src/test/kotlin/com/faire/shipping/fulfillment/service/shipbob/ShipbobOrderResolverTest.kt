package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.shipbob.ShipbobGetOrderTestHelpers
import com.faire.vendor.shipbob.models.ShipbobGetOrderResponse
import com.faire.vendor.shipbob.models.ShipbobOrderStatus
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val STORED_EXTERNAL_ORDER_ID = 100L
private const val REFERENCE_ID = "freq_reference"

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobOrderResolverTest {

    @Test
    fun `picks the only live order over cancelled ones`() {
        val liveOrder = order(id = 101, status = ShipbobOrderStatus.PROCESSING)

        val result = pick(order(id = 102, status = ShipbobOrderStatus.CANCELLED), liveOrder)

        assertThat(result).isEqualTo(ShipbobOrderResolver.Result.Found(liveOrder))
    }

    @Test
    fun `picks the latest order when every order is cancelled`() {
        val latestOrder = order(id = 102, status = ShipbobOrderStatus.CANCELLED)

        val result = pick(latestOrder, order(id = 101, status = ShipbobOrderStatus.CANCELLED))

        assertThat(result).isEqualTo(ShipbobOrderResolver.Result.Found(latestOrder))
    }

    @Test
    fun `does not pick between multiple live orders`() {
        val result = pick(
            order(id = 101, status = ShipbobOrderStatus.PROCESSING),
            order(id = 102, status = ShipbobOrderStatus.FULFILLED),
            order(id = 103, status = ShipbobOrderStatus.CANCELLED),
        )

        assertThat(result).isEqualTo(ShipbobOrderResolver.Result.MultipleLiveOrders(listOf(101, 102)))
    }

    @Test
    fun `finds no order when only the stored order or other reference ids match`() {
        val result = pick(
            order(id = STORED_EXTERNAL_ORDER_ID, status = ShipbobOrderStatus.PROCESSING),
            order(id = 101, status = ShipbobOrderStatus.PROCESSING, referenceId = "freq_other"),
        )

        assertThat(result).isEqualTo(ShipbobOrderResolver.Result.NotFound)
    }

    private fun pick(vararg orders: ShipbobGetOrderResponse): ShipbobOrderResolver.Result {
        return ShipbobOrderResolver.ReferenceOrderPicker.pick(
            storedExternalOrderId = STORED_EXTERNAL_ORDER_ID.toString(),
            referenceId = REFERENCE_ID,
            orders = orders.toList(),
        )
    }

    private fun order(
        id: Long,
        status: ShipbobOrderStatus,
        referenceId: String = REFERENCE_ID,
    ): ShipbobGetOrderResponse {
        return ShipbobGetOrderTestHelpers.createShipbobGetOrderResponse(id = id, referenceId = referenceId, status = status)
    }
}
