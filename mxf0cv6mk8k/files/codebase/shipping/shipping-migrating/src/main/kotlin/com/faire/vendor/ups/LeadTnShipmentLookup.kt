package com.faire.vendor.ups

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.persistence.ReadSession
import com.faire.shipments.backend_views.DbShippingShipmentView
import com.faire.shipments.backend_views.MigratingShipmentViewQueries
import org.joda.time.DateTime

/**
 * Resolves shipments for the UPS LeadTN SFTP flow. Queue rows created from brand-order shipment
 * events carry a [Token] so callers can use an indexed lookup; legacy rows and retry entries fall
 * back to normalized tracking code matching.
 */
object LeadTnShipmentLookup {
    /**
     * Resolves the shipment(s) tied to a LeadTN input queue row. Prefer [shipmentToken] when
     * present; otherwise fall back to tracking code lookup.
     */
    fun findInputShipment(
        session: ReadSession,
        trackingCode: String,
        shipmentToken: Token<SHIPMENT>?,
        now: DateTime,
    ): Set<DbShippingShipmentView> {
        if (shipmentToken != null) {
            return MigratingShipmentViewQueries.findByTokens(session, listOf(shipmentToken)).toSet()
        }
        return findByTrackingCode(session, trackingCode, now)
    }

    fun findByTrackingCode(
        session: ReadSession,
        trackingCode: String,
        now: DateTime,
    ): Set<DbShippingShipmentView> {
        // UPS-only flow: take an exact UPS match first, falling back to the normalized match only
        // when there is none.
        return MigratingShipmentViewQueries.findUpsShipmentByTrackingCode(session, trackingCode, now)
            .ifEmpty {
                MigratingShipmentViewQueries.findByNormalizedTrackingCode(
                    session = session,
                    trackingCode = trackingCode,
                    now = now,
                )
            }
    }

    /**
     * Redelivery guard for the LeadTN output flow, complementing the fetch-time snapshot it holds
     * separately. Both matches catch a shipment only just re-tracked to [trackingCode], which the
     * snapshot predates.
     */
    fun findForRedelivery(
        session: ReadSession,
        trackingCode: String,
        fetchedAt: DateTime,
    ): Set<DbShippingShipmentView> {
        return MigratingShipmentViewQueries.findUpsShipmentByTrackingCode(session, trackingCode, fetchedAt)
            .ifEmpty {
                MigratingShipmentViewQueries.findByNormalizedTrackingCode(
                    session = session,
                    trackingCode = trackingCode,
                    now = fetchedAt,
                )
            }
    }
}
