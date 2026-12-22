package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.shipping.api.ShipmentIssueType

object ShipmentIssueQueries {
    fun findByShipmentToken(
        session: ReadSession,
        shipmentToken: Token<SHIPMENT>,
        issueType: ShipmentIssueType? = null,
    ): List<DbShipmentIssue> {
        return session.createYawnCriteria(DbShipmentIssueTable) { issues ->
            addEq(issues.shipmentToken, shipmentToken)
            if (issueType != null) {
                addEq(issues.issueType, issueType)
            }
        }.list()
    }

    fun findActiveByShipmentTokens(
        session: ReadSession,
        shipmentTokens: Collection<Token<SHIPMENT>>,
        issueType: ShipmentIssueType? = null,
    ): List<DbShipmentIssue> {
        if (shipmentTokens.isEmpty()) return listOf()
        return session.createYawnCriteria(DbShipmentIssueTable) { issues ->
            addIn(issues.shipmentToken, shipmentTokens)
            addIsNull(issues.dismissedAt)
            if (issueType != null) {
                addEq(issues.issueType, issueType)
            }
        }.list()
    }
}
