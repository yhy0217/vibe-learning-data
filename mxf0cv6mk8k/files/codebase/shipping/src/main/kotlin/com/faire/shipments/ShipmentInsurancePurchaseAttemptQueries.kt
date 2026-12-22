package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

private const val MAX_PURCHASE_ATTEMPTS_PER_SHIPMENT = 100

object ShipmentInsurancePurchaseAttemptQueries :
    EntityQueries<DbShipmentInsurancePurchaseAttempt>(DbShipmentInsurancePurchaseAttempt::class.java) {
    fun findByShipmentToken(
        session: ReadSession,
        shipmentToken: Token<SHIPMENT>,
    ): List<DbShipmentInsurancePurchaseAttempt> {
        return session.createYawnCriteria(DbShipmentInsurancePurchaseAttemptTable) { attempts ->
            val shipments = join(attempts.shipment)
            addEq(shipments.token, shipmentToken)
            orderAsc(attempts.createdAt)
        }.maxResults(MAX_PURCHASE_ATTEMPTS_PER_SHIPMENT).list()
    }
}
