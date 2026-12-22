package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.TokenType.SHIPMENT_ISSUE
import com.faire.persistence.DbEntity
import com.faire.proto.shipping.api.ShipmentIssueType
import org.joda.time.DateTime

interface DbShipmentIssueReplicatedView : DbEntity {
    val token: Token<SHIPMENT_ISSUE>
    val shipmentToken: Token<SHIPMENT>
    val issueType: ShipmentIssueType
    val detectedAt: DateTime
    val dismissedAt: DateTime?
}
