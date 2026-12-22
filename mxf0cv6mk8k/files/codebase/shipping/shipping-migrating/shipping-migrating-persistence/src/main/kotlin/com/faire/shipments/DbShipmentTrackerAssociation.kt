package com.faire.shipments

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "shipment_tracker_associations")
@TagProductArea(ProductArea.SHIPPING)
@LoggedEntity
class DbShipmentTrackerAssociation :
    DbTimestampedEntity,
    DbShippingMigratingReplicatedEntity<ShipmentTrackerAssociationEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbShipmentTrackerAssociation>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: ShipmentTrackerAssociationEvent) = Unit

    override fun initialize(session: WriteSession, event: ShipmentTrackerAssociationEvent) =
        error("Replication not implemented for ${this::class.simpleName}")

    @Column(nullable = false, length = 64)
    lateinit var carrier: String

    @Column(name = "master_tracking_code", nullable = false, length = 255)
    lateinit var masterTrackingCode: String

    @Column(name = "child_tracking_code", nullable = false, length = 255)
    lateinit var childTrackingCode: String

    private constructor(
        carrier: String,
        masterTrackingCode: String,
        childTrackingCode: String,
    ) : super() {
        id = Id.generate()
        this.carrier = carrier
        this.masterTrackingCode = masterTrackingCode
        this.childTrackingCode = childTrackingCode
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            carrier: String,
            masterTrackingCode: String,
            childTrackingCode: String,
        ): DbShipmentTrackerAssociation {
            return session.save(
                DbShipmentTrackerAssociation(
                    carrier = carrier,
                    masterTrackingCode = masterTrackingCode,
                    childTrackingCode = childTrackingCode,
                ),
            )
        }
    }
}
