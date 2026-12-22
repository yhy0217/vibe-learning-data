package com.faire.shipments.factory

import com.faire.proto.easypost.EasyPostShipment

private const val COMMERCIAL_INVOICE_FORM_TYPE = "commercial_invoice"

/**
 * EasyPost attaches the commercial invoice of a multi-piece order only to its master parcel, and
 * that invoice covers every parcel. Copies it onto the parcels bought without one so each return
 * label can show the invoice that has to travel with it.
 */
internal object MultiPieceCommercialInvoiceSharer {
    fun shareCommercialInvoice(shipments: List<EasyPostShipment>): List<EasyPostShipment> {
        val commercialInvoice = shipments
            .flatMap { it.forms }
            .firstOrNull { it.form_type == COMMERCIAL_INVOICE_FORM_TYPE }
            ?: return shipments

        return shipments.map { shipment ->
            if (shipment.forms.any { it.form_type == COMMERCIAL_INVOICE_FORM_TYPE }) {
                shipment
            } else {
                shipment.copy(forms = shipment.forms + commercialInvoice)
            }
        }
    }
}
