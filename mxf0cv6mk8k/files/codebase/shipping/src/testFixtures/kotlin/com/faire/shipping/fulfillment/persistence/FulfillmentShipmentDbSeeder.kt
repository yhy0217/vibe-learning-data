package com.faire.shipping.fulfillment.persistence

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.FULFILLMENT_SHIPMENT
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentShipment
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentShipmentPushExclusionReason
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentShipmentQueries
import com.faire.shipping.proto.FulfillmentShipmentStatus
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.util.concurrent.atomic.AtomicLong

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentShipmentDbSeeder @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val dbFulfillmentShipmentFactory: DbFulfillmentShipment.Factory,
    private val clock: Clock,
) {
    private val externalShipmentIds = AtomicLong()

    fun seedUnlinked(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        externalShipmentId: String = nextExternalShipmentId(),
        fulfillmentVendor: FulfillmentVendor = FulfillmentVendor.SHIPBOB,
        trackingCode: String? = "1Z$externalShipmentId",
        carrier: String? = "UPS",
    ): Token<FULFILLMENT_SHIPMENT> = transactor.callPrimary { session ->
        dbFulfillmentShipmentFactory.createUnlinked(
            session = session,
            fulfillmentRequestToken = fulfillmentRequestToken,
            fulfillmentVendor = fulfillmentVendor,
            externalShipmentId = externalShipmentId,
            trackingCode = trackingCode,
            carrier = carrier,
        ).token
    }

    fun seedExcluded(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        reason: FulfillmentShipmentPushExclusionReason,
    ): Token<FULFILLMENT_SHIPMENT> {
        val token = seedUnlinked(fulfillmentRequestToken)
        transactor.callPrimary { session ->
            val fulfillmentShipment = FulfillmentShipmentQueries.findByToken(session, token)
            fulfillmentShipment.excludeFromPush(reason)
            session.update(fulfillmentShipment)
        }
        return token
    }

    fun seedLinked(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        externalShipmentId: String = nextExternalShipmentId(),
        fulfillmentVendor: FulfillmentVendor = FulfillmentVendor.SHIPBOB,
        shipmentToken: Token<SHIPMENT> = Token.generate(),
        fulfillmentShipmentStatus: FulfillmentShipmentStatus = FulfillmentShipmentStatus.AWAITING_CARRIER_PICKUP,
    ): Token<FULFILLMENT_SHIPMENT> = transactor.callPrimary { session ->
        dbFulfillmentShipmentFactory.create(
            session = session,
            fulfillmentRequestToken = fulfillmentRequestToken,
            shipmentToken = shipmentToken,
            fulfillmentVendor = fulfillmentVendor,
            externalShipmentId = externalShipmentId,
            fulfillmentShipmentStatus = fulfillmentShipmentStatus,
        ).token
    }

    fun seedUnlinkedWithPendingDelivery(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        deliveredAt: DateTime = clock.currentDateTime(),
        fulfillmentVendor: FulfillmentVendor = FulfillmentVendor.SHIPBOB,
    ): Token<FULFILLMENT_SHIPMENT> {
        val token = seedUnlinked(fulfillmentRequestToken, fulfillmentVendor = fulfillmentVendor)
        transactor.callPrimary { session ->
            val fulfillmentShipment = FulfillmentShipmentQueries.findByToken(session, token)
            fulfillmentShipment.markDeliveredBeforeLink(deliveredAt)
            session.update(fulfillmentShipment)
        }
        return token
    }

    fun seedLinkedWithPendingDelivery(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        deliveredAt: DateTime = clock.currentDateTime(),
        fulfillmentVendor: FulfillmentVendor = FulfillmentVendor.SHIPBOB,
    ): Token<FULFILLMENT_SHIPMENT> {
        val token = seedUnlinkedWithPendingDelivery(fulfillmentRequestToken, deliveredAt, fulfillmentVendor)
        link(token)
        return token
    }

    fun link(
        fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>,
        shipmentToken: Token<SHIPMENT> = Token.generate(),
    ) {
        transactor.callPrimary { session ->
            val fulfillmentShipment = FulfillmentShipmentQueries.findByToken(session, fulfillmentShipmentToken)
            fulfillmentShipment.linkShipment(
                shipmentToken = shipmentToken,
                trackingCode = fulfillmentShipment.trackingCode,
                carrier = fulfillmentShipment.carrier,
                fulfillmentCost = null,
            )
            session.update(fulfillmentShipment)
        }
    }

    private fun nextExternalShipmentId(): String = externalShipmentIds.incrementAndGet().toString()
}
