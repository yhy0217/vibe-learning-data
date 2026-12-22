package com.faire.shipping.persistence.queries

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.backend_views.TrackingCodeCaseInsensitiveIn
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.entities.DbShippingShipmentTable
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnQueryCriterion
import com.faire.yawn.query.YawnRestrictions.ge
import org.joda.time.DateTime
import kotlin.jvm.java

private const val IN_CLAUSE_CHUNK_SIZE = 250
private const val ROYALMAIL_TRACKING_CODE_VALID_PERIOD_MONTHS = 3
private const val TRACKING_CODE_RECYCLE_WINDOW_MONTHS = 6

object ShippingShipmentQueries : EntityWithTokenQueries<DbShippingShipment, SHIPMENT>(DbShippingShipment::class.java) {
    fun findShipmentIdsRequiringRefund(
        session: ReadSession,
        createdAfter: DateTime,
        createdBefore: DateTime,
    ): Set<Token<SHIPMENT>> {
        return session.createYawnProjectedCriteria(DbShippingShipmentTable) { shipments ->
            val easyPostShipment = join(shipments.easyPostShipmentRef)
            addIsNotNull(shipments.easyPostShipmentId)
            addIsNotNull(shipments.cancelledAt)
            addIsNull(easyPostShipment.refundStatus)
            addGt(shipments.createdAt, createdAfter)
            addLt(shipments.createdAt, createdBefore)
            project(shipments.token)
        }.set()
    }

    fun findByEasyPostShipmentId(session: ReadSession, easyPostShipmentId: String): List<DbShippingShipment> {
        return session.createYawnCriteria(DbShippingShipmentTable) { shipments ->
            addEq(shipments.easyPostShipmentId, easyPostShipmentId)
        }.list()
    }

    fun findByEasyPostShipmentIds(session: ReadSession, easyPostShipmentIds: List<String>): List<DbShippingShipment> {
        return session.createYawnCriteria(DbShippingShipmentTable) { shipments ->
            addIn(shipments.easyPostShipmentId, easyPostShipmentIds)
        }.list()
    }

    /**
     * There are some cases where we have duplicate tracking IDs, for which EasyPost will return the same tracker.
     * As a result, we have to return a list to avoid non-unique exceptions.
     */
    fun findByEasyPostTrackerId(session: ReadSession, easyPostTrackerId: String): List<DbShippingShipment> {
        return session.createYawnCriteria(DbShippingShipmentTable) { shipments ->
            addEq(shipments.easyPostTrackerId, easyPostTrackerId)
        }.list()
    }

    fun findOwnerByShipmentTokens(
        session: ReadSession,
        shipmentTokens: Collection<Token<SHIPMENT>>,
    ): Map<Token<SHIPMENT>, Token<*>> {
        if (shipmentTokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbShippingShipmentTable) { shipments ->
            addIn(shipments.token, shipmentTokens.toSet())
            project(
                YawnProjections.triple(
                    shipments.token,
                    shipments.owningEntityType,
                    shipments.owningEntityIdentifier,
                ),
            )
        }.list().mapNotNull { (shipmentToken, owningEntityType, owningEntityIdentifier) ->
            owningEntityType.ownerToken(owningEntityIdentifier)?.let { shipmentToken to it }
        }.toMap()
    }

    /**
     * Like [findOwnerByShipmentTokens], but keyed by EasyPost shipment id. Resolves the Main-shipping
     * routing key for ingresses that hold only `easyPostShipmentId`s, omitting ids that are unknown or
     * have no owner.
     */
    fun findOwnerByEasyPostShipmentIds(
        session: ReadSession,
        easyPostShipmentIds: Collection<String>,
    ): Map<String, Token<*>> {
        if (easyPostShipmentIds.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbShippingShipmentTable) { shipments ->
            addIn(shipments.easyPostShipmentId, easyPostShipmentIds.toSet())
            project(
                YawnProjections.triple(
                    shipments.easyPostShipmentId,
                    shipments.owningEntityType,
                    shipments.owningEntityIdentifier,
                ),
            )
        }.list().mapNotNull { (easyPostShipmentId, owningEntityType, owningEntityIdentifier) ->
            if (easyPostShipmentId == null) return@mapNotNull null
            owningEntityType.ownerToken(owningEntityIdentifier)?.let { easyPostShipmentId to it }
        }.toMap()
    }

    /**
     * Like [findOwnerByShipmentTokens], but keyed by EasyPost tracker id, and returning every owner
     * a tracker id resolves to (a tracker id can rarely belong to shipments of more than one owner)
     * rather than collapsing to a single one. Omits ids that are unknown or have no owner.
     */
    fun findOwnersByEasyPostTrackerIds(
        session: ReadSession,
        easyPostTrackerIds: Collection<String>,
    ): Map<String, Set<Token<*>>> {
        if (easyPostTrackerIds.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbShippingShipmentTable) { shipments ->
            addIn(shipments.easyPostTrackerId, easyPostTrackerIds.toSet())
            project(
                YawnProjections.triple(
                    shipments.easyPostTrackerId,
                    shipments.owningEntityType,
                    shipments.owningEntityIdentifier,
                ),
            )
        }.list().mapNotNull { (easyPostTrackerId, owningEntityType, owningEntityIdentifier) ->
            if (easyPostTrackerId == null) return@mapNotNull null
            owningEntityType.ownerToken(owningEntityIdentifier)?.let { easyPostTrackerId to it }
        }.groupBy({ (easyPostTrackerId, _) -> easyPostTrackerId }, { (_, owner) -> owner })
            .mapValues { (_, owners) -> owners.toSet() }
    }

    /**
     * To prevent issues when Royalmail recycle tracking codes, the query is restricted to
     * trackers used in the last 3 months.
     */
    fun findRoyalmailShipmentsByTrackingCodes(
        session: ReadSession,
        trackingCodes: Collection<String>,
        now: DateTime,
    ): Set<DbShippingShipment> {
        if (trackingCodes.isEmpty()) {
            return setOf()
        }

        return trackingCodes
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { trackingCodeChunk ->
                session.createYawnCriteria(DbShippingShipmentTable) { shipments ->
                    if (session.isCockroachDB()) {
                        add(YawnQueryCriterion(TrackingCodeCaseInsensitiveIn(trackingCodeChunk)))
                    } else {
                        addIn(shipments.trackingCode, trackingCodeChunk.toSet())
                    }
                    addEq(shipments.provider, ShipmentCarrier.ROYAL_MAIL)
                    addGe(shipments.updatedAt, now.minusMonths(ROYALMAIL_TRACKING_CODE_VALID_PERIOD_MONTHS))
                }.list()
            }.toSet()
    }

    /**
     * Returns every shipment each `normalized_tracking_code` matches, with the carrier that shipped
     * it, its fulfillment method and when it was created, so callers decide what to do with an
     * ambiguous, other-carrier or other-flow code rather than having one silently picked for them.
     * Deliberately agnostic to carrier and fulfillment method: scoping the match in SQL would make a
     * rejected shipment indistinguishable from an unknown tracking code, so callers filter on
     * [ShipmentTrackingCodeMatch.provider] and [ShipmentTrackingCodeMatch.fulfillmentMethod] and can
     * count what they reject. Callers must pass codes already put through
     * [com.faire.shipments.normalizeForTrackingCodeLookup].
     *
     * Restricted to the last 6 months, guarding against shipping companies recycling tracking codes.
     */
    fun findShipmentTokensByNormalizedTrackingCodes(
        session: ReadSession,
        normalizedTrackingCodes: Collection<String>,
        now: DateTime,
    ): Map<String, Set<ShipmentTrackingCodeMatch>> {
        if (normalizedTrackingCodes.isEmpty()) return mapOf()
        val recycleWindowStart = now.minusMonths(TRACKING_CODE_RECYCLE_WINDOW_MONTHS)
        return normalizedTrackingCodes
            .asSequence()
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnProjectedCriteria(DbShippingShipmentTable) { shipments ->
                    addIn(shipments.normalizedTrackingCode, chunk.toSet())
                    addOr(
                        ge(shipments.createdAt, recycleWindowStart),
                        ge(shipments.trackingCodeUpdatedAt, recycleWindowStart),
                    )
                    project(
                        ShipmentTrackingCodeMatchRowProjection.create(
                            normalizedTrackingCode = shipments.normalizedTrackingCode,
                            shipmentToken = shipments.token,
                            provider = shipments.provider,
                            fulfillmentMethod = shipments.fulfillmentMethod,
                            createdAt = shipments.createdAt,
                        ),
                    )
                }.list()
            }.mapNotNull { row ->
                row.normalizedTrackingCode?.let { normalizedTrackingCode ->
                    normalizedTrackingCode to ShipmentTrackingCodeMatch(
                        shipmentToken = row.shipmentToken,
                        provider = row.provider,
                        fulfillmentMethod = row.fulfillmentMethod,
                        createdAt = row.createdAt,
                    )
                }
            }.groupBy({ (normalizedTrackingCode, _) -> normalizedTrackingCode }, { (_, match) -> match })
            .mapValues { (_, matches) -> matches.toSet() }
    }
}
