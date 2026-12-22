package com.faire.shipments.jobs

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.event.EventPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.RefreshShipmentFromTrackingEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Publishes shipment-refresh requests as [RefreshShipmentFromTrackingEvent]s. The shipping
 * service consumer translates the event into an [UpdateOrderShipmentJob].
 */
@Singleton
@TagProductArea(ProductArea.SHIPPING)
class ShipmentRefreshPublisher @Inject internal constructor(
    private val eventPublisher: EventPublisher,
) {
    /** Refresh the given shipments immediately. */
    fun publish(shipmentTokens: List<Token<SHIPMENT>>) {
        publishInternal(shipmentTokens, delayHours = 0)
    }

    /** Refresh the given shipments after [delayHours] hours. */
    fun delayedPublish(shipmentTokens: List<Token<SHIPMENT>>, delayHours: Int) {
        publishInternal(shipmentTokens, delayHours)
    }

    private fun publishInternal(shipmentTokens: List<Token<SHIPMENT>>, delayHours: Int) {
        for (token in shipmentTokens) {
            eventPublisher.publish(RefreshShipmentFromTrackingEvent(shipmentToken = token, delayHours = delayHours))
        }
    }
}
