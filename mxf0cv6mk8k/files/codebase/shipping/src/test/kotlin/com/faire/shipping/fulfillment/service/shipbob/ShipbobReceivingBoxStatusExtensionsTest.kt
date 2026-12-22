package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.shipbob.models.ShipbobReceivingBoxStatus
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.Status as ContainerStatus

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobReceivingBoxStatusExtensionsTest {

    @Test
    fun `maps each box status onto its Faire container status`() {
        assertThat(mapped("Awaiting")).isEqualTo(ContainerStatus.AWAITING)
        assertThat(mapped("Arrived")).isEqualTo(ContainerStatus.ARRIVED)
        assertThat(mapped("Counting")).isEqualTo(ContainerStatus.RECEIVING)
        assertThat(mapped("Stowing")).isEqualTo(ContainerStatus.RECEIVING)
        assertThat(mapped("InternalTransfer")).isEqualTo(ContainerStatus.RECEIVING)
        assertThat(mapped("Completed")).isEqualTo(ContainerStatus.STOWED)
        assertThat(mapped("Cancelled")).isEqualTo(ContainerStatus.CANCELLED)
    }

    @Test
    fun `the webhook spelling of the terminal state maps to stowed`() {
        assertThat(mapped("Stowed")).isEqualTo(ContainerStatus.STOWED)
    }

    private fun mapped(boxStatus: String): ContainerStatus = ShipbobReceivingBoxStatus.fromVendorValue(boxStatus)!!.toContainerStatus()
}
