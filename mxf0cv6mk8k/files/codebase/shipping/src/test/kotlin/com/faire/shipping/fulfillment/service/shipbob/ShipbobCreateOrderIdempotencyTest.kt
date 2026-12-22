package com.faire.shipping.fulfillment.service.shipbob

import com.faire.api.isIllegalArgumentException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retrofit.FakeCall
import com.faire.vendor.shipbob.ShipbobServiceApi
import com.faire.vendor.shipbob.models.ShipbobGetOrderResponse
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobCreateOrderIdempotencyTest {

    @Test
    fun `fetchExistingOrderIdByReferenceId returns order id when referenceId matches`() {
        val shipbobServiceApi = mockk<ShipbobServiceApi>()
        every {
            shipbobServiceApi.listOrders(
                authorization = "auth",
                channelId = "123",
                referenceIds = "ref-1",
            )
        } returns FakeCall.mockSuccess(200) {
            listOf(
                ShipbobGetOrderResponse(
                    id = 42L,
                    referenceId = "ref-1",
                    orderNumber = null,
                    status = null,
                    shipments = null,
                ),
            )
        }

        val orderId = ShipbobCreateOrderIdempotency.fetchExistingOrderIdByReferenceId(
            shipbobServiceApi = shipbobServiceApi,
            authorization = "auth",
            channelId = "123",
            referenceId = "ref-1",
        )

        assertThat(orderId).isEqualTo(42L)
    }

    @Test
    fun `fetchExistingOrderIdByReferenceId throws when listOrders returns no matching referenceId`() {
        val shipbobServiceApi = mockk<ShipbobServiceApi>()
        every {
            shipbobServiceApi.listOrders(
                authorization = "auth",
                channelId = "123",
                referenceIds = "ref-1",
            )
        } returns FakeCall.mockSuccess(200) {
            listOf(
                ShipbobGetOrderResponse(
                    id = 99L,
                    referenceId = "different-ref",
                    orderNumber = null,
                    status = null,
                    shipments = null,
                ),
            )
        }

        assertThatThrownBy {
            ShipbobCreateOrderIdempotency.fetchExistingOrderIdByReferenceId(
                shipbobServiceApi = shipbobServiceApi,
                authorization = "auth",
                channelId = "123",
                referenceId = "ref-1",
            )
        }.isIllegalArgumentException(
            "ShipBob createOrder reported existing ReferenceId=ref-1 but listOrders returned no match",
        )
    }
}
