package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.shipping.api.ShipmentIssueType.DUTIES_PAYMENT_REQUESTED
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
class ShipmentIssueDetectionService @Inject internal constructor() {
    fun hasDutiesPaymentRequested(messages: List<String?>): Boolean {
        if (messages.isEmpty()) return false

        return messages.any { message ->
            message != null && DUTIES_PAYMENT_REQUESTED_PATTERNS.any { pattern ->
                message.contains(pattern, ignoreCase = true)
            }
        }
    }

    fun hasDutiesMessageToProcess(
        session: ReadSession,
        shipmentToken: Token<SHIPMENT>,
        messages: List<String?>,
    ): Boolean {
        val hasDutiesPaymentRequested = hasDutiesPaymentRequested(messages)

        return hasDutiesPaymentRequested && ShipmentIssueQueries.findByShipmentToken(
            session = session,
            shipmentToken = shipmentToken,
            issueType = DUTIES_PAYMENT_REQUESTED,
        ).isEmpty()
    }

    companion object {
        val DUTIES_PAYMENT_REQUESTED_PATTERNS = listOf(
            "duties and taxes are awaiting payment",
            "duties or taxes are due",
            "import charges are due",
            "held until duties and taxes are paid",
            "refused to pay duties or taxes",
            "ups has initiated contact with the receiver or importer for duty and tax payment",
        )
    }
}
