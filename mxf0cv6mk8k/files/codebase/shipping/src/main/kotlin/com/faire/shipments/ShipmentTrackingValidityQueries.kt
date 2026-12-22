package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

private const val IN_CLAUSE_CHUNK_SIZE = 250

object ShipmentTrackingValidityQueries {
    fun findByShipmentToken(
        session: ReadSession,
        shipmentToken: Token<SHIPMENT>,
    ): DbShipmentTrackingValidity? {
        return session.createYawnCriteria(DbShipmentTrackingValidityTable) { validities ->
            addEq(validities.shipmentToken, shipmentToken)
        }.uniqueResult()
    }

    fun findByShipmentTokens(
        session: ReadSession,
        shipmentTokens: Collection<Token<SHIPMENT>>,
    ): List<DbShipmentTrackingValidity> {
        return shipmentTokens
            .asSequence()
            .distinct()
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { shipmentTokenChunk ->
                session.createYawnCriteria(DbShipmentTrackingValidityTable) { validities ->
                    addIn(validities.shipmentToken, shipmentTokenChunk.toSet())
                }.list()
            }
            .toList()
    }
}
