package com.faire.shipping.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT_TRACKER
import com.faire.common.mapNotNullToSet
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ChildEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbSoftDeleteEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.shipments.ShipmentTrackerEvent
import com.faire.shipments.ShipmentTrackerReplicationEvent
import com.faire.shipments.backend_views.TrackedStatuses
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.UnkeyedShipmentMigratingEntity
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "shipment_trackers")
@TagProductArea(ProductArea.SHIPPING)
@LoggedEntity
class DbShipmentTracker internal constructor() :
    DbTimestampedEntity(),
    Wireable<ShipmentTracker>,
    PublishableEntity<ShipmentTrackerEvent>,
    DbEntity,
    DbShippingMigratingReplicatedEntity<ShipmentTrackerEvent>,
    UnkeyedShipmentMigratingEntity,
    ChildEntity,
    DbSoftDeleteEntity {

    @javax.persistence.Id
    override lateinit var id: Id<DbShipmentTracker>

    @Column
    @Version
    override var version: Long = 0
        set(value) {
            field = value
            sourceVersion = value + 1
        }

    @Column
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: ShipmentTrackerEvent) = Unit

    override fun initialize(session: WriteSession, event: ShipmentTrackerEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @Column
    var token: Token<SHIPMENT_TRACKER>? = null
        internal set

    @Column
    override var isDeleted: Boolean = false

    @Column
    var trackingCode: String? = null

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    lateinit var carrier: ShipmentTrackingCarrier

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    lateinit var vendor: ShipmentTrackingVendor

    @Column
    var vendorTrackerId: String? = null

    @Column
    var vendorShipmentId: String? = null

    @Column
    var trackingUrl: String? = null

    @Column
    @LoggedEntity.Skip
    @SerializeAsJson
    var trackedStatuses: TrackedStatuses? = null

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    lateinit var status: TrackingStatus

    @Column
    var lastTrackingUpdate: DateTime? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    lateinit var shipment: DbShippingShipment

    override fun parentEntities(): List<DbEntity> = listOf(shipment)

    fun setTrackedStatuses(shipmentTracker: ShipmentTracker) {
        val statuses = shipmentTracker.trackingDetails.mapNotNullToSet { detail ->
            detail.status
        }
        this.trackedStatuses = TrackedStatuses(statuses = statuses)
    }

    override fun toWire(wireAdapter: WireAdapter): ShipmentTracker {
        return ShipmentTracker(
            trackingCode = trackingCode,
            carrier = carrier,
            vendor = vendor,
            vendorTrackerId = vendorTrackerId,
            vendorShipmentId = vendorShipmentId,
            status = status,
            trackingUrl = trackingUrl,
        )
    }

    fun toReplicationEvent(): ShipmentTrackerReplicationEvent = ShipmentTrackerReplicationEvent(
        shipmentToken = shipment.token,
        version = version,
        carrier = carrier,
        vendor = vendor,
        trackingCode = trackingCode,
        vendorTrackerId = vendorTrackerId,
        vendorShipmentId = vendorShipmentId,
        trackingUrl = trackingUrl,
        trackedStatuses = trackedStatuses?.statuses,
        status = status,
        lastTrackingUpdate = lastTrackingUpdate,
    )

    override fun getEvent(wireAdapter: WireAdapter): ShipmentTrackerEvent {
        return ShipmentTrackerEvent(
            token = shipment.token,
            version = version,
            trackingStatus = status,
            shipmentTrackerToken = token,
            trackingUrl = trackingUrl,
            trackingCode = trackingCode,
            carrier = carrier,
            vendor = vendor,
            trackedStatuses = trackedStatuses?.statuses,
            lastTrackingUpdate = lastTrackingUpdate,
            vendorTrackerId = vendorTrackerId,
            vendorShipmentId = vendorShipmentId,
        )
    }

    internal fun ensureToken() {
        token = token ?: Token.generate()
    }
}
