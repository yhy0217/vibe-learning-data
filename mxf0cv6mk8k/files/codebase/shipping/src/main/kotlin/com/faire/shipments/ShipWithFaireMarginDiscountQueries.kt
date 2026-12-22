package com.faire.shipments

import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ShippingApiVendor

/**
 * A collection of queries for [DbShipWithFaireMarginDiscount].
 */
object ShipWithFaireMarginDiscountQueries {

    fun findShipWithFaireMarginDiscount(
        session: ReadSession,
        apiVendor: ShippingApiVendor,
        apiVendorOrderId: String,
        provider: String,
        service: String,
    ): DbShipWithFaireMarginDiscount? {
        return session.createYawnCriteria(DbShipWithFaireMarginDiscountTable) { shipWithFaireMarginDiscounts ->
            addEq(shipWithFaireMarginDiscounts.apiVendor, apiVendor)
            addEq(shipWithFaireMarginDiscounts.apiVendorOrderId, apiVendorOrderId)
            addEq(shipWithFaireMarginDiscounts.provider, provider)
            addEq(shipWithFaireMarginDiscounts.service, service)
        }.uniqueResult()
    }
}
