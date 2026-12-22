package com.faire.shipments.factory

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.easypost.EasyPostForm
import com.faire.proto.easypost.EasyPostShipment
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val MASTER_INVOICE = EasyPostForm(
    id = "form_master",
    form_type = "commercial_invoice",
    form_url = "https://easypost.com/form_master.pdf",
)
private val QR_CODE = EasyPostForm(id = "form_qr", form_type = "label_qr_code", form_url = "https://easypost.com/qr.png")

@TagProductArea(ProductArea.SHIPPING)
internal class MultiPieceCommercialInvoiceSharerTest {
    @Test
    fun `copies the master parcel's commercial invoice onto parcels without one`() {
        val master = EasyPostShipment(id = "shp_master", forms = listOf(MASTER_INVOICE))
        val child = EasyPostShipment(id = "shp_child", forms = listOf(QR_CODE))

        val shared = MultiPieceCommercialInvoiceSharer.shareCommercialInvoice(listOf(master, child))

        assertThat(shared.map { it.forms }).containsExactly(
            listOf(MASTER_INVOICE),
            listOf(QR_CODE, MASTER_INVOICE),
        )
    }

    @Test
    fun `keeps each parcel's own commercial invoice`() {
        val otherInvoice = MASTER_INVOICE.copy(id = "form_other", form_url = "https://easypost.com/form_other.pdf")
        val shipments = listOf(
            EasyPostShipment(id = "shp_1", forms = listOf(MASTER_INVOICE)),
            EasyPostShipment(id = "shp_2", forms = listOf(otherInvoice)),
        )

        assertThat(MultiPieceCommercialInvoiceSharer.shareCommercialInvoice(shipments)).isEqualTo(shipments)
    }

    @Test
    fun `leaves parcels unchanged when none has a commercial invoice`() {
        val shipments = listOf(
            EasyPostShipment(id = "shp_1", forms = listOf(QR_CODE)),
            EasyPostShipment(id = "shp_2"),
        )

        assertThat(MultiPieceCommercialInvoiceSharer.shareCommercialInvoice(shipments)).isEqualTo(shipments)
    }
}
