package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT_DOCUMENT
import com.faire.common.TokenType.SHIPMENT_DOCUMENT_BATCH
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjections
import org.joda.time.DateTime

/**
 * Queries for [DbShipmentDocument].
 */
object ShipmentDocumentQueries :
    EntityWithTokenQueries<DbShipmentDocument, SHIPMENT_DOCUMENT>(DbShipmentDocument::class.java) {
    fun findByBatchToken(
        session: ReadSession,
        shipmentDocumentBatchToken: Token<SHIPMENT_DOCUMENT_BATCH>,
        isDeleted: Boolean? = null,
    ): List<DbShipmentDocument> {
        return session.createYawnCriteria(DbShipmentDocumentTable) { shipmentDocuments ->
            val shipmentDocumentBatches = join(shipmentDocuments.shipmentDocumentBatch)
            addEq(shipmentDocumentBatches.token, shipmentDocumentBatchToken)
            if (isDeleted != null) {
                addEq(shipmentDocuments.isDeleted, isDeleted)
            }
            orderAsc(shipmentDocuments.createdAt)
        }.list()
    }

    /**
     * Returns the documents of the brand order's most recent non-canceled batch, or an empty list
     * when the brand order has no such batch.
     */
    fun findByBrandOrderToken(
        session: ReadSession,
        brandOrderToken: Token<BRAND_ORDER>,
        isDeleted: Boolean? = null,
    ): List<DbShipmentDocument> {
        val dbShipmentDocumentBatch = ShipmentDocumentBatchQueries
            .findValidByBrandOrderToken(session, brandOrderToken)
            ?: return listOf()

        return findByBatchToken(
            session = session,
            shipmentDocumentBatchToken = dbShipmentDocumentBatch.token,
            isDeleted = isDeleted,
        )
    }

    fun findBrandOrderTokensByTokens(
        session: ReadSession,
        shipmentDocumentTokens: Collection<Token<SHIPMENT_DOCUMENT>>,
    ): Map<Token<SHIPMENT_DOCUMENT>, Token<BRAND_ORDER>> {
        if (shipmentDocumentTokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbShipmentDocumentTable) { shipmentDocuments ->
            val shipmentDocumentBatches = join(shipmentDocuments.shipmentDocumentBatch)
            addIn(shipmentDocuments.token, shipmentDocumentTokens.toSet())
            project(YawnProjections.pair(shipmentDocuments.token, shipmentDocumentBatches.brandOrderToken))
        }.list().toMap()
    }

    fun getShipmentDocumentsOlderThanYears(
        session: ReadSession,
        afterToken: Token<SHIPMENT_DOCUMENT>?,
        now: DateTime,
        years: Int = 1,
        maxResults: Int = 100,
    ): List<Token<SHIPMENT_DOCUMENT>> {
        val endDate = now.minusYears(years)
        val startDate = endDate.minusMonths(1)

        return session.createYawnProjectedCriteria(DbShipmentDocumentTable) { shipmentDocuments ->
            addGe(shipmentDocuments.createdAt, startDate)
            addLe(shipmentDocuments.createdAt, endDate)
            orderAsc(shipmentDocuments.token)
            if (afterToken != null) {
                addGt(shipmentDocuments.token, afterToken)
            }
            project(shipmentDocuments.token)
        }.maxResults(maxResults).list()
    }
}
