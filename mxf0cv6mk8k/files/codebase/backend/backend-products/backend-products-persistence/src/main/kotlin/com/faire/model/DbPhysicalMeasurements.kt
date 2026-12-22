package com.faire.model

import com.faire.api.requireRequest
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.logging.proto.ProductArea.PRODUCTS_PLATFORM
import com.faire.core.protos.MeasurementsWireable
import com.faire.orders.DbOrderPhysicalMeasurements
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
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

private val logger = Logger.getLogger(PRODUCTS_PLATFORM)

@YawnEntity
@Entity(name = "physical_measurements")
@Table(name = "physical_measurements")
@LoggedEntity
@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
class DbPhysicalMeasurements :
    DbTimestampedEntity,
    MeasurementsWireable,
    DbOrderPhysicalMeasurements {
    internal constructor(
        session: WriteSession,
        massUnit: MassUnit?,
        weight: Double?,
        distanceUnit: DistanceUnit?,
        length: Double?,
        width: Double?,
        height: Double?,
    ) : super() {
        id = Id.generate()
        applyMeasurements(
            session = session,
            massUnit = massUnit,
            weight = weight,
            distanceUnit = distanceUnit,
            length = length,
            width = width,
            height = height,
        )
    }

    internal constructor(session: WriteSession, measurements: Measurements?) : this(
        session = session,
        massUnit = measurements?.massUnit,
        weight = measurements?.weight,
        distanceUnit = measurements?.distanceUnit,
        length = measurements?.length,
        width = measurements?.width,
        height = measurements?.height,
    )

    @javax.persistence.Id
    override lateinit var id: Id<DbPhysicalMeasurements>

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
        get() = weightValue?.let { Weight(it, massUnit ?: MassUnit.POUNDS) }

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

    protected fun applyMeasurements(
        session: WriteSession,
        massUnit: MassUnit?,
        weight: Double?,
        distanceUnit: DistanceUnit?,
        length: Double?,
        width: Double?,
        height: Double?,
    ): DbPhysicalMeasurements {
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

        return apply {
            this.massUnit = massUnit
            this.weightValue = weight
            this.distanceUnit = distanceUnit
            this.length = length
            this.width = width
            this.height = height
        }
    }

    fun applyMeasurements(
        session: WriteSession,
        measurements: Measurements,
    ): DbPhysicalMeasurements = applyMeasurements(
        session = session,
        massUnit = measurements.massUnit,
        weight = measurements.weight,
        distanceUnit = measurements.distanceUnit,
        length = measurements.length,
        width = measurements.width,
        height = measurements.height,
    )

    fun sync(measurements: Measurements) {
        this.massUnit = measurements.massUnit
        this.weightValue = measurements.weight
        this.distanceUnit = measurements.distanceUnit
        this.length = measurements.length
        this.width = measurements.width
        this.height = measurements.height
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(session: WriteSession, measurements: Measurements?): DbPhysicalMeasurements {
            if ((measurements?.massUnit == null && measurements?.weight != null) ||
                (
                    measurements?.distanceUnit == null &&
                        (measurements?.length != null || measurements?.width != null || measurements?.height != null)
                    )
            ) {
                logger.info(
                    "Creating DbPhysicalMeasurements with values ${measurements.massUnit ?: "NULL"} " +
                        "${measurements.weight ?: "NULL"} ${measurements.distanceUnit ?: "NULL"} " +
                        "${measurements.length ?: "NULL"} ${measurements.width ?: "NULL"} ${measurements.height ?: "NULL"}",
                )
            }

            return session.save(DbPhysicalMeasurements(session = session, measurements = measurements))
        }

        fun update(
            session: WriteSession,
            dbMeasurements: DbPhysicalMeasurements,
            measurements: Measurements,
        ): DbPhysicalMeasurements {
            if ((measurements.massUnit == null && measurements.weight != null) ||
                (
                    measurements.distanceUnit == null &&
                        (measurements.length != null || measurements.width != null || measurements.height != null)
                    )
            ) {
                logger.info(
                    "Updating DbPhysicalMeasurement ${dbMeasurements.id} with values " +
                        "${measurements.massUnit ?: "NULL"} ${measurements.weight ?: "NULL"} " +
                        "${measurements.distanceUnit ?: "NULL"} ${measurements.length ?: "NULL"} " +
                        "${measurements.width ?: "NULL"} ${measurements.height ?: "NULL"}",
                )
            }

            val dbUpdatedMeasurements = dbMeasurements.applyMeasurements(session, measurements)
            return session.update(dbUpdatedMeasurements)
        }

        fun clone(session: WriteSession, dbMeasurements: DbPhysicalMeasurements): DbPhysicalMeasurements {
            var weight = dbMeasurements.weight
            // TODO(FD-116619): Remove after physical_measurements backfill is finished
            if (weight?.weightValue != null && weight.weightUnit == null) {
                weight = Weight(weight.weightValue, MassUnit.POUNDS)
            }
            val dimension = dbMeasurements.dimension
            return session.save(
                DbPhysicalMeasurements(
                    session = session,
                    massUnit = weight?.weightUnit,
                    weight = weight?.weightValue,
                    distanceUnit = dimension?.unit,
                    length = dimension?.length,
                    width = dimension?.width,
                    height = dimension?.height,
                ),
            )
        }
    }
}
