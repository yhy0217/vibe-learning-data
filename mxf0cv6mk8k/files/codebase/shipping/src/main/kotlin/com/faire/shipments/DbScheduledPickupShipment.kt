package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.shipping.ScheduledPickupShipment
import com.faire.proto.shipping.ScheduledPickupShipment.PickupState
import com.faire.shipments.backend_views.DbMonolithReplicatedShipment
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.ScheduledPickupShippingDbMigrationConfiguration.UnkeyedScheduledPickupMigratingEntity
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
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
@Entity(name = "scheduled_pickup_shipments")
@Table(name = "scheduled_pickup_shipments")
@TagProductArea(ProductArea.SHIPPING)
class DbScheduledPickupShipment :
    DbTimestampedEntity,
    Wireable<ScheduledPickupShipment>,
    DbShippingMigratingReplicatedEntity<ScheduledPickupShipmentEvent>,
    UnkeyedScheduledPickupMigratingEntity {
    private constructor(
        scheduledPickup: DbScheduledPickup,
        shipmentToken: Token<SHIPMENT>,
        state: PickupState,
    ) : super() {
        this.id = Id.generate()
        this.scheduledPickup = scheduledPickup
        this.shipmentToken = shipmentToken
        this.state = state
    }

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: ScheduledPickupShipmentEvent) = Unit

    override fun initialize(session: WriteSession, event: ScheduledPickupShipmentEvent): Unit =
        error("Replication not implemented for ${{this::class.simpleName}}")

    @javax.persistence.Id
    override lateinit var id: Id<DbScheduledPickupShipment>

    @Column
    @Version
    var version: Long = 0

    @Column(name = "pickup_state")
    @Enumerated(EnumType.STRING)
    lateinit var state: PickupState
        protected set

    @Column
    lateinit var shipmentToken: Token<SHIPMENT>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    lateinit var scheduledPickup: DbScheduledPickup
        protected set

    fun cancel() {
        state = PickupState.CANCELLED
    }

    override fun toWire(wireAdapter: WireAdapter): ScheduledPickupShipment {
        return ScheduledPickupShipment(
            version = version,
            state = state,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            dbScheduledPickup: DbScheduledPickup,
            dbShipment: DbMonolithReplicatedShipment,
            state: PickupState = PickupState.SCHEDULED,
        ): DbScheduledPickupShipment {
            return session.save(
                DbScheduledPickupShipment(
                    scheduledPickup = dbScheduledPickup,
                    shipmentToken = dbShipment.token,
                    state = state,
                ),
            )
        }
    }
}
