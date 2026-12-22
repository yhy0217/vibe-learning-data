package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.service.shipbob.ShipbobOrderReconciliationResolver.ReconciliationDecision
import com.faire.vendor.shipbob.ShipbobGetOrderTestHelpers
import com.faire.vendor.shipbob.models.ShipbobOrderStatus
import com.faire.vendor.shipbob.models.ShipbobShipmentStatus
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val ORDER_ID = 364436187L

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobOrderReconciliationResolverTest {

    @Test
    fun `creates all shipments when the order is fulfilled and fully labelled`() {
        val shipments = listOf(
            ShipbobGetOrderTestHelpers.createShipbobShipment(id = 1L, orderId = ORDER_ID),
            ShipbobGetOrderTestHelpers.createShipbobShipment(id = 2L, orderId = ORDER_ID),
        )
        val decision = ShipbobOrderReconciliationResolver.resolve(
            ShipbobGetOrderTestHelpers.createShipbobGetOrderResponse(id = ORDER_ID, shipments = shipments),
        )

        assertThat(decision).isEqualTo(ReconciliationDecision.CreateShipments(shipments))
    }

    @Test
    fun `excludes cancelled shipments but creates the labelled remainder`() {
        val cancelledShipment = ShipbobGetOrderTestHelpers.createShipbobShipment(
            id = 1L,
            orderId = ORDER_ID,
            status = ShipbobShipmentStatus.CANCELLED,
            tracking = null,
        )
        val labelledShipment = ShipbobGetOrderTestHelpers.createShipbobShipment(id = 2L, orderId = ORDER_ID)
        val decision = ShipbobOrderReconciliationResolver.resolve(
            ShipbobGetOrderTestHelpers.createShipbobGetOrderResponse(
                id = ORDER_ID,
                shipments = listOf(cancelledShipment, labelledShipment),
            ),
        )

        assertThat(decision).isEqualTo(ReconciliationDecision.CreateShipments(listOf(labelledShipment)))
    }

    @Test
    fun `abandons when the order is cancelled`() {
        val decision = ShipbobOrderReconciliationResolver.resolve(
            ShipbobGetOrderTestHelpers.createShipbobGetOrderResponse(id = ORDER_ID, status = ShipbobOrderStatus.CANCELLED),
        )

        assertThat(decision).isEqualTo(ReconciliationDecision.Abandon("Order $ORDER_ID is cancelled in ShipBob"))
    }

    @Test
    fun `flags a vendor exception when the order is in exception`() {
        val decision = ShipbobOrderReconciliationResolver.resolve(
            ShipbobGetOrderTestHelpers.createShipbobGetOrderResponse(id = ORDER_ID, status = ShipbobOrderStatus.EXCEPTION),
        )

        assertThat(decision).isEqualTo(ReconciliationDecision.VendorException("Order $ORDER_ID is in exception in ShipBob"))
    }

    @Test
    fun `flags a vendor exception when a shipment is on hold`() {
        val decision = ShipbobOrderReconciliationResolver.resolve(
            ShipbobGetOrderTestHelpers.createShipbobGetOrderResponse(
                id = ORDER_ID,
                status = ShipbobOrderStatus.PARTIALLY_FULFILLED,
                shipments = listOf(
                    ShipbobGetOrderTestHelpers.createShipbobShipment(id = 1L, orderId = ORDER_ID),
                    ShipbobGetOrderTestHelpers.createShipbobShipment(
                        id = 2L,
                        orderId = ORDER_ID,
                        status = ShipbobShipmentStatus.ON_HOLD,
                    ),
                ),
            ),
        )

        assertThat(decision)
            .isEqualTo(ReconciliationDecision.VendorException("Order $ORDER_ID has shipments in exception or on hold: [2]"))
    }

    @Test
    fun `reports active fulfillment when ShipBob is processing the order`() {
        val order = ShipbobGetOrderTestHelpers.createShipbobGetOrderResponse(
            id = ORDER_ID,
            status = ShipbobOrderStatus.PROCESSING,
        )

        assertThat(ShipbobOrderReconciliationResolver.reportsActiveFulfillment(order)).isTrue()
    }

    @Test
    fun `does not report active fulfillment while ShipBob is in import review`() {
        val order = ShipbobGetOrderTestHelpers.createShipbobGetOrderResponse(
            id = ORDER_ID,
            status = ShipbobOrderStatus.IMPORT_REVIEW,
        )

        assertThat(ShipbobOrderReconciliationResolver.reportsActiveFulfillment(order)).isFalse()
    }

    @Test
    fun `does not report active fulfillment when ShipBob omits the order status`() {
        val order = ShipbobGetOrderTestHelpers.createShipbobGetOrderResponse(id = ORDER_ID, status = null)

        assertThat(ShipbobOrderReconciliationResolver.reportsActiveFulfillment(order)).isFalse()
    }

    @Test
    fun `skips when the order is not fulfilled yet`() {
        val decision = ShipbobOrderReconciliationResolver.resolve(
            ShipbobGetOrderTestHelpers.createShipbobGetOrderResponse(
                id = ORDER_ID,
                status = ShipbobOrderStatus.PROCESSING,
                shipments = listOf(ShipbobGetOrderTestHelpers.createShipbobShipment(orderId = ORDER_ID)),
            ),
        )

        assertThat(decision)
            .isEqualTo(ReconciliationDecision.Skip("Order $ORDER_ID is not fully shipped (status: PROCESSING)"))
    }

    @Test
    fun `skips when the order has no shipments`() {
        val decision = ShipbobOrderReconciliationResolver.resolve(
            ShipbobGetOrderTestHelpers.createShipbobGetOrderResponse(id = ORDER_ID, shipments = listOf()),
        )

        assertThat(decision).isEqualTo(ReconciliationDecision.Skip("Order $ORDER_ID has no non-cancelled shipments"))
    }

    @Test
    fun `skips when any shipment is missing a tracking number`() {
        val decision = ShipbobOrderReconciliationResolver.resolve(
            ShipbobGetOrderTestHelpers.createShipbobGetOrderResponse(
                id = ORDER_ID,
                shipments = listOf(
                    ShipbobGetOrderTestHelpers.createShipbobShipment(id = 1L, orderId = ORDER_ID),
                    ShipbobGetOrderTestHelpers.createShipbobShipment(
                        id = 2L,
                        orderId = ORDER_ID,
                        tracking = ShipbobGetOrderTestHelpers.createShipbobShipmentTracking(trackingNumber = null),
                    ),
                ),
            ),
        )

        assertThat(decision)
            .isEqualTo(ReconciliationDecision.Skip("Order $ORDER_ID has shipments without tracking: [2]"))
    }

    @Test
    fun `skips when any shipment is missing a carrier`() {
        val decision = ShipbobOrderReconciliationResolver.resolve(
            ShipbobGetOrderTestHelpers.createShipbobGetOrderResponse(
                id = ORDER_ID,
                shipments = listOf(
                    ShipbobGetOrderTestHelpers.createShipbobShipment(
                        id = 3L,
                        orderId = ORDER_ID,
                        tracking = ShipbobGetOrderTestHelpers.createShipbobShipmentTracking(carrier = null),
                    ),
                ),
            ),
        )

        assertThat(decision)
            .isEqualTo(ReconciliationDecision.Skip("Order $ORDER_ID has shipments without tracking: [3]"))
    }
}
