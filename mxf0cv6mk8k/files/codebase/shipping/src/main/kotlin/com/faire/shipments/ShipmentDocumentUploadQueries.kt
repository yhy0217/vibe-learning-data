package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT_DOCUMENT_BATCH
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

/**
 * Queries for [DbShipmentDocumentUpload].
 */
object ShipmentDocumentUploadQueries :
    EntityQueries<DbShipmentDocumentUpload>(DbShipmentDocumentUpload::class.java) {
    fun findByBatchToken(
        session: ReadSession,
        shipmentDocumentBatchToken: Token<SHIPMENT_DOCUMENT_BATCH>,
    ): List<DbShipmentDocumentUpload> {
        return session.createYawnCriteria(DbShipmentDocumentUploadTable) { uploads ->
            val shipmentDocuments = join(uploads.shipmentDocument)
            val shipmentDocumentBatches = join(shipmentDocuments.shipmentDocumentBatch)
            addEq(shipmentDocumentBatches.token, shipmentDocumentBatchToken)
            orderAsc(uploads.createdAt)
        }.list()
    }
}
