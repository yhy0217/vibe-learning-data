package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentItemQuantities
import com.faire.vendor.shipbob.models.ShipbobReceivingStatus
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobReceivingStatusExtensionsTest {

    @Test
    fun `maps each vendor status onto its Faire status`() {
        assertThat(mapped("Awaiting")).isEqualTo(Status.AWAITING)
        assertThat(mapped("Arrived")).isEqualTo(Status.ARRIVED)
        assertThat(mapped("PartiallyArrived")).isEqualTo(Status.ARRIVED)
        assertThat(mapped("ArrivedAtHub")).isEqualTo(Status.ARRIVED)
        assertThat(mapped("PartiallyArrivedAtHub")).isEqualTo(Status.ARRIVED)
        assertThat(mapped("Processing")).isEqualTo(Status.RECEIVING)
        assertThat(mapped("ProcessingAtHub")).isEqualTo(Status.RECEIVING)
        assertThat(mapped("InternalTransfer")).isEqualTo(Status.RECEIVING)
        assertThat(mapped("Completed")).isEqualTo(Status.COMPLETED_WITHOUT_DISCREPANCIES)
        assertThat(mapped("Cancelled")).isEqualTo(Status.CANCELLED)
    }

    @Test
    fun `only Completed and Cancelled are terminal`() {
        assertThat(ShipbobReceivingStatus.entries.filter { it.isTerminal })
            .containsExactlyInAnyOrder(ShipbobReceivingStatus.COMPLETED, ShipbobReceivingStatus.CANCELLED)
    }

    @Test
    fun `different vendor statuses legitimately collapse onto one Faire status`() {
        assertThat(mapped("Partially Arrived At Hub")).isEqualTo(mapped("Arrived At Hub"))
        assertThat(mapped("Processing At Hub")).isEqualTo(mapped("Internal Transfer"))
    }

    @Test
    fun `Completed splits on whether the shipment has discrepancies`() {
        val completed = ShipbobReceivingStatus.fromVendorValue("Completed")!!

        with(completed) {
            assertThat(toInboundShipmentStatus(listOf(item(expected = 4, stowed = 4))))
                .isEqualTo(Status.COMPLETED_WITHOUT_DISCREPANCIES)
            assertThat(toInboundShipmentStatus(listOf(item(expected = 4, stowed = 1))))
                .isEqualTo(Status.COMPLETED_WITH_DISCREPANCIES)
        }
    }

    @Test
    fun `only Completed consults quantities`() {
        val mismatched = listOf(item(expected = 4, stowed = 1))
        val others = ShipbobReceivingStatus.entries - ShipbobReceivingStatus.COMPLETED

        for (status in others) {
            assertThat(status.toInboundShipmentStatus(mismatched))
                .isEqualTo(status.toInboundShipmentStatus(listOf()))
        }
    }

    @Test
    fun `never emits a Faire-only brand portal status`() {
        val brandPortalOnly = listOf(Status.DRAFT, Status.SUBMITTED, Status.FAILED)
        val mismatched = listOf(item(expected = 4, stowed = 1))

        for (status in ShipbobReceivingStatus.entries) {
            assertThat(status.toInboundShipmentStatus(mismatched)).isNotIn(brandPortalOnly)
            assertThat(status.toInboundShipmentStatus(listOf())).isNotIn(brandPortalOnly)
        }
    }

    private fun mapped(vendorStatus: String): Status =
        ShipbobReceivingStatus.fromVendorValue(vendorStatus)!!.toInboundShipmentStatus(listOf())

    private fun item(
        expected: Int,
        stowed: Int,
    ): FulfillmentInboundShipmentItemQuantities = FulfillmentInboundShipmentItemQuantities(
        expectedQuantity = expected,
        stowedQuantity = stowed,
    )
}
