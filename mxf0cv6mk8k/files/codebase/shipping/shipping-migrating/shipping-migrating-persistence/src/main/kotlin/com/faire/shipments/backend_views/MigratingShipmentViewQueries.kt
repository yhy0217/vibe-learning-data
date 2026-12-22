package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.normalizeForTrackingCodeLookup
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnQueryCriterion
import com.faire.yawn.query.YawnRestrictions.ge
import org.joda.time.DateTime
import kotlin.jvm.java

/**
 * Queries for the [DbShippingShipmentView] entity. These queries are meant to be kept in-sync with [ShipmentQueries]
 * in monolith. This is because the [DbShippingShipmentView] is used to migrate data from the monolith to the
 * shipping service, after which [ShipmentQueries] will be removed.
 */
object MigratingShipmentViewQueries :
    EntityWithTokenQueries<DbShippingShipmentView, SHIPMENT>(DbShippingShipmentView::class.java) {
    /**
     * Scoped to UPS shipments. Used by the UPS LeadTN SFTP flow so an exact tracking-code match on
     * another carrier can't be mistaken for the UPS shipment. To prevent issues when shipping
     * companies recycle tracking codes the query is restricted to tracking codes used in the last
     * 6 months.
     */
    fun findUpsShipmentByTrackingCode(
        session: ReadSession,
        trackingCode: String,
        now: DateTime,
    ): Set<DbShippingShipmentView> {
        return session.createYawnCriteria(DbShippingShipmentViewTable) { dbShipment ->
            if (session.isCockroachDB()) {
                add(YawnQueryCriterion(TrackingCodeCaseInsensitiveEquals(trackingCode)))
            } else {
                addEq(dbShipment.trackingCode, trackingCode)
            }
            addEq(dbShipment.provider, ShipmentCarrier.UPS)
            addOr(
                ge(dbShipment.createdAt, now.minusMonths(6)),
                ge(dbShipment.trackingCodeUpdatedAt, now.minusMonths(6)),
            )
        }.set()
    }

    /**
     * Like [findUpsShipmentByTrackingCode], but tolerant of punctuation and whitespace differences
     * between the looked-up code and the stored one (e.g. `1Z 999-AA1 234` matches `1Z999AA1234`):
     * both sides are reduced to their alphanumeric form. Used by the UPS LeadTN SFTP flow, where
     * codes arrive in UPS display format.
     *
     * Matches `normalized_tracking_code` directly, so this is a plain indexed equality and carries
     * the same 6-month recycling window as the exact-match path. The column's collation is
     * case-insensitive on both MySQL and CRDB, so no `lower()` wrapper is needed.
     */
    fun findByNormalizedTrackingCode(
        session: ReadSession,
        trackingCode: String,
        now: DateTime,
    ): Set<DbShippingShipmentView> {
        return session.createYawnCriteria(DbShippingShipmentViewTable) { dbShipment ->
            addEq(dbShipment.provider, ShipmentCarrier.UPS)
            addEq(dbShipment.normalizedTrackingCode, trackingCode.normalizeForTrackingCodeLookup())
            addOr(
                ge(dbShipment.createdAt, now.minusMonths(6)),
                ge(dbShipment.trackingCodeUpdatedAt, now.minusMonths(6)),
            )
        }.set()
    }

    /**
     * Resolves brand-or-retailer owner tokens (the Main-shipping routing key) keyed by shipment
     * token, omitting shipments that are unknown or have no owner. Projects only the owner columns
     * rather than hydrating the full view.
     *
     * Reads whichever database the current session targets. [ShipmentRoutingKeyResolver] calls this
     * against each backing database to locate the shipment and recover its stable routing key.
     */
    fun findOwnerByShipmentTokens(
        session: ReadSession,
        shipmentTokens: Collection<Token<SHIPMENT>>,
    ): Map<Token<SHIPMENT>, Token<*>> {
        if (shipmentTokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbShippingShipmentViewTable) { dbShipment ->
            addIn(dbShipment.token, shipmentTokens.toSet())
            project(
                YawnProjections.triple(
                    dbShipment.token,
                    dbShipment.owningEntityType,
                    dbShipment.owningEntityIdentifier,
                ),
            )
        }.list().mapNotNull { (shipmentToken, owningEntityType, owningEntityIdentifier) ->
            owningEntityType.ownerToken(owningEntityIdentifier)?.let { shipmentToken to it }
        }.toMap()
    }
}
