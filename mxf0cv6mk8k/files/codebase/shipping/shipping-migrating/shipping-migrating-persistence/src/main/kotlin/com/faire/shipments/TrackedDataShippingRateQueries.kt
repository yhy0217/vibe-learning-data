package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shipments.backend_views.DbShippingTrackedDataShippingRateView
import com.faire.shipments.backend_views.DbShippingTrackedDataShippingRateViewTable

object TrackedDataShippingRateQueries {
    fun findByShipmentToken(
        session: ReadSession,
        shipmentToken: Token<SHIPMENT>,
    ): List<DbShippingTrackedDataShippingRateView> {
        return session.createYawnCriteria(DbShippingTrackedDataShippingRateViewTable) { rates ->
            addEq(rates.shipmentToken, shipmentToken)
        }.list()
    }

    fun findAllByBrandShipmentTokens(
        session: ReadSession,
        shipmentTokens: List<Token<SHIPMENT>>,
    ): List<DbShippingTrackedDataShippingRateView> {
        return session.createYawnCriteria(DbShippingTrackedDataShippingRateViewTable) { rates ->
            addIn(rates.shipmentToken, shipmentTokens)
        }.list()
    }
}
