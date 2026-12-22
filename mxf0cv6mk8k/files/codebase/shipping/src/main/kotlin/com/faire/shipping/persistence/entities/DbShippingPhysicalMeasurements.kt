package com.faire.shipping.persistence.entities

import com.faire.api.requireRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.MeasurementsWireable
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.product.ProductPhysicalMeasurementsConstraints.MAX_VALUE_EXCLUSIVE
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.proto.measurements.Weight
import com.faire.shipments.PhysicalMeasurementsReplicatedView
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.UnkeyedShipmentMigratingEntity
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity(name = "shipping_physical_measurements")
@Table(name = "physical_measurements")
@LoggedEntity
@TagProductArea(ProductArea.SHIPPING)
class DbShippingPhysicalMeasurements :
    DbTimestampedEntity,
    PhysicalMeasurementsReplicatedView,
    MeasurementsWireable,
    UnkeyedShipmentMigratingEntity {
    private constructor(measurements: Measurements?) : super() {
        this.id = Id.generate()
        if (measurements != null) {
            applyMeasurements(
                massUnit = measurements.massUnit,
                weight = measurements.weight,
                distanceUnit = measurements.distanceUnit,
                length = measurements.length,
                width = measurements.width,
                height = measurements.height,
            )
        }
    }

    @javax.persistence.Id
    override lateinit var id: Id<DbShippingPhysicalMeasurements>

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    override var massUnit: MassUnit? = null
        protected set

    @Column(name = "weight")
    override var weightValue: Double? = null
        protected set

    override val weight: Weight?
        get() = weightValue?.let { Weight(weightValue = it, weightUnit = massUnit ?: MassUnit.POUNDS) }

    @Column
    @Enumerated(EnumType.STRING)
    override var distanceUnit: DistanceUnit? = null
        protected set

    @Column
    override var length: Double? = null
        protected set

    @Column
    override var width: Double? = null
        protected set

    @Column
    override var height: Double? = null
        protected set

    override val dimension: Dimension?
        get() {
            if (length == null && width == null && height == null) return null
            return Dimension(length = length, width = width, height = height, unit = distanceUnit)
        }

    private fun applyMeasurements(
        massUnit: MassUnit?,
        weight: Double?,
        distanceUnit: DistanceUnit?,
        length: Double?,
        width: Double?,
        height: Double?,
    ) {
        if (length != null) {
            requireRequest(0 <= length && length < MAX_VALUE_EXCLUSIVE) {
                "Please enter a valid length up to 1,000,000."
            }
        }
        if (width != null) {
            requireRequest(0 <= width && width < MAX_VALUE_EXCLUSIVE) {
                "Please enter a valid width up to 1,000,000."
            }
        }
        if (height != null) {
            requireRequest(0 <= height && height < MAX_VALUE_EXCLUSIVE) {
                "Please enter a valid height up to 1,000,000."
            }
        }
        if (weight != null) {
            requireRequest(0 <= weight && weight < MAX_VALUE_EXCLUSIVE) {
                "Please enter a valid weight up to 1,000,000."
            }
        }

        this.massUnit = massUnit
        this.weightValue = weight
        this.distanceUnit = distanceUnit
        this.length = length
        this.width = width
        this.height = height
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(session: WriteSession, measurements: Measurements?): DbShippingPhysicalMeasurements {
            return session.save(DbShippingPhysicalMeasurements(measurements = measurements))
        }
    }
}
