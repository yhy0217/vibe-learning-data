package com.faire.shipping.persistence.queries

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.persistence.EntityQueries
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.addMigratingEqIgnoreCase
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.shipments.MostValidShipmentTrackerSelector
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShipmentTrackerTable
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.yawn.project.YawnProjections
import org.joda.time.DateTime

private const val TRACKER_VALID_PERIOD_MONTHS = 3
private const val IN_CLAUSE_CHUNK_SIZE = 250

object ShipmentTrackerQueries : EntityQueries<DbShipmentTracker>(
    DbShipmentTracker::class.java,
) {
    /**
     * To prevent issues when shipping companies recycle tracking codes, the query is restricted to
     * trackers used in the last 3 months. If multiple results are returned, the most recently updated should be used.
     */
    fun findShipmentTrackers(
        session: ReadSession,
        dbShipment: DbShippingShipment,
        carrier: ShipmentTracker.ShipmentTrackingCarrier,
        trackingCode: String?,
        now: DateTime,
    ): List<DbShipmentTracker> {
        return session.createYawnCriteria(DbShipmentTrackerTable) { shipmentTrackers ->
            addEq(shipmentTrackers.shipment.foreignKey, dbShipment.id)
            addEq(shipmentTrackers.carrier, carrier)
            addGe(shipmentTrackers.updatedAt, now.minusMonths(TRACKER_VALID_PERIOD_MONTHS))
            addEq(shipmentTrackers.isDeleted, false)
            orderAsc(shipmentTrackers.createdAt)

            if (trackingCode == null) {
                addIsNull(shipmentTrackers.trackingCode)
            } else {
                addMigratingEqIgnoreCase(session, shipmentTrackers.trackingCode, trackingCode)
            }
        }.list()
    }

    /**
     * There can be cases where we have multiple DbShipmentTracker for given vendorTrackerId.
     */
    fun findByVendorTrackerId(session: ReadSession, vendorTrackerId: String): List<DbShipmentTracker> {
        return session.createYawnCriteria(DbShipmentTrackerTable) { dbShipmentTracker ->
            addEq(dbShipmentTracker.vendorTrackerId, vendorTrackerId)
            addEq(dbShipmentTracker.isDeleted, false)
            orderAsc(dbShipmentTracker.createdAt)
        }.list()
    }

    fun findByVendorShipmentId(session: ReadSession, vendorShipmentId: String): List<DbShipmentTracker> {
        return session.createYawnCriteria(DbShipmentTrackerTable) { dbShipmentTracker ->
            addEq(dbShipmentTracker.vendorShipmentId, vendorShipmentId)
            addEq(dbShipmentTracker.isDeleted, false)
            orderAsc(dbShipmentTracker.createdAt)
        }.list()
    }

    /**
     * Resolves the owning shipment tokens for each vendor tracker id (a tracker id can rarely belong
     * to more than one shipment), for routing callers that must recover a shipment's owner when the
     * shipment-view row does not (yet) carry the tracker id.
     */
    fun findShipmentTokensByVendorTrackerIds(
        session: ReadSession,
        vendorTrackerIds: Collection<String>,
    ): Map<String, Set<Token<SHIPMENT>>> {
        if (vendorTrackerIds.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbShipmentTrackerTable) { dbShipmentTracker ->
            val shipment = join(dbShipmentTracker.shipment)
            addIn(dbShipmentTracker.vendorTrackerId, vendorTrackerIds.toSet())
            addEq(dbShipmentTracker.isDeleted, false)
            project(YawnProjections.pair(dbShipmentTracker.vendorTrackerId, shipment.token))
        }.list().mapNotNull { (vendorTrackerId, shipmentToken) ->
            if (vendorTrackerId == null) return@mapNotNull null
            vendorTrackerId to shipmentToken
        }.groupBy({ (vendorTrackerId, _) -> vendorTrackerId }, { (_, shipmentToken) -> shipmentToken })
            .mapValues { (_, shipmentTokens) -> shipmentTokens.toSet() }
    }

    /**
     * The "most valid" tracker of each of [dbShipments] that has one, keyed by shipment id.
     *
     * Batched so that callers iterating over several shipments issue a single query, and so that the
     * candidate set is snapshotted before any tracker writes happen in the same transaction.
     *
     * A shipment's candidates are its live trackers whose tracking code matches the shipment's, per
     * [MostValidShipmentTrackerSelector.matches]. Among those, the winner is the one with the highest
     * [com.faire.proto.data.Shipment.TrackingStatus] ordinal. That ranking is semantic rather than
     * alphabetical, while [DbShipmentTracker.status] is persisted as `@Enumerated(EnumType.STRING)` into a
     * `VARCHAR(64)` column, so it cannot be expressed as a SQL `ORDER BY` on the status column and has to be
     * resolved in memory over the loaded candidates.
     */
    fun findMostValidByShipments(
        session: ReadSession,
        dbShipments: Collection<DbShippingShipment>,
    ): Map<Id<DbShippingShipment>, DbShipmentTracker> {
        if (dbShipments.isEmpty()) return mapOf()

        val liveTrackersByShipmentId = findLiveByShipmentIds(session, dbShipments.map { it.id })
        return dbShipments.mapNotNull { dbShipment ->
            val dbShipmentTracker = MostValidShipmentTrackerSelector.select(
                candidates = liveTrackersByShipmentId[dbShipment.id].orEmpty(),
                shipmentTrackingCode = dbShipment.trackingCode,
                shipmentProvider = dbShipment.provider,
                trackingCode = { it.trackingCode },
                status = { it.status },
                createdAt = { it.createdAt },
            ) ?: return@mapNotNull null
            dbShipment.id to dbShipmentTracker
        }.toMap()
    }

    fun findMostValidByShipmentOrNull(
        session: ReadSession,
        dbShipment: DbShippingShipment,
    ): DbShipmentTracker? {
        return findMostValidByShipments(session, listOf(dbShipment))[dbShipment.id]
    }

    fun findByVendorShipmentIds(
        session: ReadSession,
        vendorShipmentIds: Collection<String>,
    ): List<DbShipmentTracker> {
        if (vendorShipmentIds.isEmpty()) {
            return listOf()
        }

        return vendorShipmentIds
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { vendorShipmentIdChunk ->
                session.createYawnCriteria(DbShipmentTrackerTable) { dbShipmentTracker ->
                    addIn(dbShipmentTracker.vendorShipmentId, vendorShipmentIdChunk.toSet())
                    addEq(dbShipmentTracker.isDeleted, false)
                    orderAsc(dbShipmentTracker.createdAt)
                }.list()
            }
    }

    /**
     * Deliberately uncapped: because duplicates are soft-deleted as they are found, the number of live
     * trackers per shipment is bounded to a handful. A `maxResults` cap would silently truncate the
     * candidate set and change which tracker is selected.
     */
    private fun findLiveByShipmentIds(
        session: ReadSession,
        shipmentIds: Collection<Id<DbShippingShipment>>,
    ): Map<Id<DbShippingShipment>, List<DbShipmentTracker>> {
        return shipmentIds
            .distinct()
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { shipmentIdChunk ->
                session.createYawnCriteria(DbShipmentTrackerTable) { dbShipmentTracker ->
                    addIn(dbShipmentTracker.shipment.foreignKey, shipmentIdChunk.toSet())
                    addEq(dbShipmentTracker.isDeleted, false)
                    orderAsc(dbShipmentTracker.createdAt)
                    orderAsc(dbShipmentTracker.id)
                }.list()
            }
            .groupBy { it.shipment.id }
    }
}
