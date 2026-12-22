package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT_DOCUMENT_BATCH
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

/**
 * Queries for [DbShipmentDocumentBatch].
 */
object ShipmentDocumentBatchQueries :
    EntityWithTokenQueries<DbShipmentDocumentBatch, SHIPMENT_DOCUMENT_BATCH>(DbShipmentDocumentBatch::class.java) {

    fun findValidByBrandOrderToken(
        session: ReadSession,
        brandOrderToken: Token<BRAND_ORDER>,
    ): DbShipmentDocumentBatch? {
        return findNonCanceledByBrandOrderToken(session, brandOrderToken).maxByOrNull { it.createdAt }
    }

    fun findNonCanceledByBrandOrderToken(
        session: ReadSession,
        brandOrderToken: Token<BRAND_ORDER>,
    ): List<DbShipmentDocumentBatch> {
        return session.createYawnCriteria(DbShipmentDocumentBatchTable) { shipmentDocumentBatches ->
            addEq(shipmentDocumentBatches.brandOrderToken, brandOrderToken)
            addIsNull(shipmentDocumentBatches.canceledAt)
            orderAsc(shipmentDocumentBatches.createdAt)
        }.list()
    }
}
