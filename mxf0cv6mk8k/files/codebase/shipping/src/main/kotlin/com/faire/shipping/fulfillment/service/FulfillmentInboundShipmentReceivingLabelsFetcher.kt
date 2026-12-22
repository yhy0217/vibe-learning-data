package com.faire.shipping.fulfillment.service

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentReceivingLabelsFetcher @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val fulfillmentVendorClient: FulfillmentVendorClient,
) {
    class ReceivingLabelsPdf(val fileName: String, val pdfBytes: ByteArray)

    fun fetch(
        brandToken: Token<BRAND>,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
    ): ReceivingLabelsPdf {
        val vendorId = transactor.callPrimaryReadOnly { session ->
            val dbInboundShipment = FulfillmentInboundShipmentQueries.singleOrNullByTokenAndBrand(
                session = session,
                inboundShipmentToken = inboundShipmentToken,
                brandToken = brandToken,
            ) ?: throw ApiException.notFound(inboundShipmentToken, "Inbound shipment not found")
            dbInboundShipment.vendorId
                ?: throw ApiException.conflict("Inbound shipment has not been submitted yet")
        }

        val pdfBytes = try {
            fulfillmentVendorClient.fetchInboundShipmentReceivingLabels(brandToken, vendorId)
        } catch (_: FulfillmentVendorClientException.ReceivingLabelsNotReady) {
            throw ApiException.conflict("Receiving labels for this inbound shipment are not ready yet")
        } catch (_: FulfillmentVendorClientException.RateLimited) {
            throw ApiException.serviceUnavailable("Too many requests to the fulfillment partner, try again in a minute")
        }
        val fileName = "${vendorId}_ReceivingLabel.pdf"
        return ReceivingLabelsPdf(fileName = fileName, pdfBytes = PdfTitleWriter.withTitle(pdfBytes, fileName))
    }
}
