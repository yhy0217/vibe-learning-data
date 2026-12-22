package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

private const val IN_CLAUSE_CHUNK_SIZE = 250

object ShipmentPhysicalMeasurementsQueries : EntityQueries<DbShipmentPhysicalMeasurements>(
    DbShipmentPhysicalMeasurements::class.java,
) {
    fun findByShipmentToken(
        session: ReadSession,
        shipmentToken: Token<SHIPMENT>,
    ): List<DbShipmentPhysicalMeasurements> {
        return findByShipmentTokens(session, listOf(shipmentToken))[shipmentToken].orEmpty()
    }

    fun findByShipmentTokens(
        session: ReadSession,
        shipmentTokens: Collection<Token<SHIPMENT>>,
    ): Map<Token<SHIPMENT>, List<DbShipmentPhysicalMeasurements>> {
        if (shipmentTokens.isEmpty()) return mapOf()

        return shipmentTokens
            .toSet()
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbShipmentPhysicalMeasurementsTable) { shipmentPhysicalMeasurements ->
                    val shipments = join(shipmentPhysicalMeasurements.shipment)
                    addIn(shipments.token, chunk)
                }.list()
            }
            .groupBy { it.shipment.token }
    }
}
