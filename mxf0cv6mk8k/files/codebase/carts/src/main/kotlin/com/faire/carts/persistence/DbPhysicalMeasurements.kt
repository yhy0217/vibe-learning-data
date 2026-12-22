package com.faire.carts.persistence

import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.proto.measurements.Weight
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "physical_measurements")
class DbPhysicalMeasurements : DbEntity, Wireable<Measurements> {
    @javax.persistence.Id
    @Column
    override lateinit var id: Id<DbPhysicalMeasurements>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var massUnit: MassUnit? = null
        protected set

    @Column(name = "weight")
    protected var weightValue: Double? = null

    val weight: Weight?
        get() = weightValue?.let { Weight(it, massUnit ?: MassUnit.POUNDS) }

    @Column
    @Enumerated(EnumType.STRING)
    protected var distanceUnit: DistanceUnit? = null

    @Column
    protected var length: Double? = null

    @Column
    protected var width: Double? = null

    @Column
    protected var height: Double? = null

    val dimension: Dimension?
        get() {
            if (length == null && width == null && height == null) return null

            return Dimension(length = length, width = width, height = height, unit = distanceUnit)
        }

    override fun toWire(wireAdapter: WireAdapter): Measurements {
        return Measurements(
            massUnit = massUnit,
            weight = weightValue,
            distanceUnit = distanceUnit,
            length = length,
            width = width,
            height = height,
        )
    }

    fun sync(measurements: Measurements) {
        this.massUnit = measurements.massUnit
        this.weightValue = measurements.weight
        this.distanceUnit = measurements.distanceUnit
        this.length = measurements.length
        this.width = measurements.width
        this.height = measurements.height
    }

    internal object Factory {
        fun syncOrCreate(
            session: WriteSession,
            dbPhysicalMeasurements: DbPhysicalMeasurements?,
            measurements: Measurements,
        ): DbPhysicalMeasurements {
            if (dbPhysicalMeasurements == null) {
                val dbMeasurement = DbPhysicalMeasurements().apply {
                    id = Id.generate()
                    sync(measurements)
                }
                return session.save(dbMeasurement)
            }

            dbPhysicalMeasurements.sync(measurements)
            return session.update(dbPhysicalMeasurements)
        }
    }
}
