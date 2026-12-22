package com.faire.shipments.documents

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.proto.shipping.ShipmentDocument
import org.joda.time.DateTime

/** Carrier client for shipment related documents uploads */
internal interface ShipmentDocumentApiClient {

    fun uploadDocuments(
        shipmentDocuments: List<ShipmentDocument>,
        shipFromCountry: Country,
        trackingCodes: Set<String>,
        expectedShipDate: DateTime,
        shipmentTokens: List<Token<SHIPMENT>> = listOf(),
    ): UploadDocumentsResult

    /** Data class for upload attempts results */
    data class UploadDocumentsResult(
        val batchResults: Map<String, Result<UploadResult>>,
        val documentsResults: Map<ShipmentDocument, Result<UploadResult>>,
    )

    /** Container for result of an upload */
    data class UploadResult(
        val id: String?,
    )
}
