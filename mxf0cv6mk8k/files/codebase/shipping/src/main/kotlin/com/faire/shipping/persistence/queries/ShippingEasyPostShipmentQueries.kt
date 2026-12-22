package com.faire.shipping.persistence.queries

import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.easypost.EasyPostShipment
import com.faire.shipping.persistence.entities.DbEasyPostShipmentTable

object ShippingEasyPostShipmentQueries {
    fun findShipmentIdsWithRefundSubmitted(session: ReadSession): List<String> {
        return session.createYawnProjectedCriteria(DbEasyPostShipmentTable) { shipments ->
            addEq(shipments.refundStatus, EasyPostShipment.RefundStatus.submitted)
            project(shipments.shipmentId)
        }.list()
    }
}
