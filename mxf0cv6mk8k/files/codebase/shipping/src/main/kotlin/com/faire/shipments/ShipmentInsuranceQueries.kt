package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object ShipmentInsuranceQueries : EntityQueries<DbShipmentInsurance>(DbShipmentInsurance::class.java) {
    fun singleOrNullByShipmentToken(
        session: ReadSession,
        shipmentToken: Token<SHIPMENT>,
    ): DbShipmentInsurance? {
        return session.createYawnCriteria(DbShipmentInsuranceTable) { insurances ->
            val shipments = join(insurances.shipment)
            addEq(shipments.token, shipmentToken)
        }.uniqueResult()
    }
}
