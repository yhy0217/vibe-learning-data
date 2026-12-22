package com.faire.shipments

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.proto.data.ShipmentDataSourceEnum.ShipmentDataSource
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.UnkeyedShipmentMigratingEntity
import com.faire.shipping.persistence.entities.DbShippingPhysicalMeasurements
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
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
@Table(name = "shipment_physical_measurements")
@LoggedEntity
@TagProductArea(ProductArea.SHIPPING)
class DbShipmentPhysicalMeasurements :
    DbTimestampedEntity,
    DbShippingMigratingReplicatedEntity<ShipmentPhysicalMeasurementsEvent>,
    UnkeyedShipmentMigratingEntity {
    private constructor(
        physicalMeasurements: DbShippingPhysicalMeasurements,
        shipment: DbShippingShipment,
        source: ShipmentDataSource,
    ) : super() {
        this.id = Id.generate()
        this.physicalMeasurements = physicalMeasurements
        this.shipment = shipment
        this.source = source
    }

    @javax.persistence.Id
    override lateinit var id: Id<DbShipmentPhysicalMeasurements>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: ShipmentPhysicalMeasurementsEvent) = Unit

    override fun initialize(session: WriteSession, event: ShipmentPhysicalMeasurementsEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    lateinit var shipment: DbShippingShipment
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    lateinit var physicalMeasurements: DbShippingPhysicalMeasurements
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var source: ShipmentDataSource
        protected set

    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            dbShipment: DbShippingShipment,
            dbPhysicalMeasurements: DbShippingPhysicalMeasurements,
            source: ShipmentDataSource,
        ): DbShipmentPhysicalMeasurements {
            return session.save(
                DbShipmentPhysicalMeasurements(
                    physicalMeasurements = dbPhysicalMeasurements,
                    shipment = dbShipment,
                    source = source,
                ),
            )
        }
    }
}
