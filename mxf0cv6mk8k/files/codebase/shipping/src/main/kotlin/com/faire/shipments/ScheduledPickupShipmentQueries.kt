package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.shipping.ScheduledPickupShipment.PickupState

private const val IN_CLAUSE_CHUNK_SIZE = 250

object ScheduledPickupShipmentQueries : EntityQueries<DbScheduledPickupShipment>(DbScheduledPickupShipment::class.java) {
    fun findByShipmentTokensAndState(
        session: ReadSession,
        shipmentTokens: Collection<Token<SHIPMENT>>,
        state: PickupState,
    ): List<DbScheduledPickupShipment> {
        if (shipmentTokens.isEmpty()) return listOf()

        return shipmentTokens
            .toSet()
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbScheduledPickupShipmentTable) { scheduledPickupShipments ->
                    join(scheduledPickupShipments.scheduledPickup)
                    addIn(scheduledPickupShipments.shipmentToken, chunk)
                    addEq(scheduledPickupShipments.state, state)
                }.list()
            }
    }
}
