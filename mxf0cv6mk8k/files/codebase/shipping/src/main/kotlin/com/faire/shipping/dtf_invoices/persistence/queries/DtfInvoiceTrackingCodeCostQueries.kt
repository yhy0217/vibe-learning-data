package com.faire.shipping.dtf_invoices.persistence.queries

import com.faire.common.Token
import com.faire.common.TokenType.DTF_INVOICE_TRACKING_CODE_COST
import com.faire.common.TokenType.SHIPMENT
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shipping.dtf_invoices.persistence.entities.DbDtfInvoiceTrackingCodeCost
import com.faire.shipping.dtf_invoices.persistence.entities.DbDtfInvoiceTrackingCodeCostTable

private const val IN_CLAUSE_CHUNK_SIZE = 250

object DtfInvoiceTrackingCodeCostQueries :
    EntityWithTokenQueries<DbDtfInvoiceTrackingCodeCost, DTF_INVOICE_TRACKING_CODE_COST>(
        DbDtfInvoiceTrackingCodeCost::class.java,
    ) {
    fun findByShipmentTokens(
        session: ReadSession,
        shipmentTokens: Collection<Token<SHIPMENT>>,
    ): Map<Token<SHIPMENT>, DbDtfInvoiceTrackingCodeCost> {
        if (shipmentTokens.isEmpty()) return mapOf()
        return shipmentTokens
            .distinct()
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbDtfInvoiceTrackingCodeCostTable) { cost ->
                    addIn(cost.shipmentToken, chunk.toSet())
                }.list()
            }.associateBy { it.shipmentToken }
    }
}
