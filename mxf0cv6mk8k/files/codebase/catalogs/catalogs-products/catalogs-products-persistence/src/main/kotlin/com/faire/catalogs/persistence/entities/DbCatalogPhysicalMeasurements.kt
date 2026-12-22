package com.faire.catalogs.persistence.entities

import com.faire.api.requireRequest
import com.faire.catalogs.persistence.queries.PhysicalMeasurementsQueries
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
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

private val logger = Logger.getLogger(ProductArea.PRODUCTS_PLATFORM)

@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
@YawnEntity
@Entity
@Table(name = "physical_measurements")
@LoggedEntity
class DbCatalogPhysicalMeasurements :
    DbTimestampedEntity,
    Wireable<Measurements> {

    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogPhysicalMeasurements>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    protected var massUnit: MassUnit? = null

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

    private constructor(measurements: Measurements?) : super() {
        id = Id.generate()
        if (measurements != null) {
            applyMeasurements(measurements)
        }
    }

    val dimension: Dimension?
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
    ): DbCatalogPhysicalMeasurements {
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

        return this
    }

    private fun applyMeasurements(
        measurements: Measurements,
    ): DbCatalogPhysicalMeasurements = applyMeasurements(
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

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(session: WriteSession, measurements: Measurements?): DbCatalogPhysicalMeasurements {
            if ((measurements?.massUnit == null && measurements?.weight != null) ||
                (
                    measurements?.distanceUnit == null &&
                        (measurements?.length != null || measurements?.width != null || measurements?.height != null)
                    )
            ) {
                logger.info(
                    "Creating DbCatalogPhysicalMeasurements with values ${measurements.massUnit ?: "NULL"} " +
                        "${measurements.weight ?: "NULL"} ${measurements.distanceUnit ?: "NULL"} " +
                        "${measurements.length ?: "NULL"} ${measurements.width ?: "NULL"} " +
                        "${measurements.height ?: "NULL"}",
                )
            }

            return session.save(DbCatalogPhysicalMeasurements(measurements = measurements))
        }

        fun update(
            session: WriteSession,
            dbMeasurements: DbCatalogPhysicalMeasurements,
            measurements: Measurements,
        ): DbCatalogPhysicalMeasurements {
            if ((measurements.massUnit == null && measurements.weight != null) ||
                (
                    measurements.distanceUnit == null &&
                        (measurements.length != null || measurements.width != null || measurements.height != null)
                    )
            ) {
                logger.info(
                    "Updating DbCatalogPhysicalMeasurements ${dbMeasurements.id} with values " +
                        "${measurements.massUnit ?: "NULL"} ${measurements.weight ?: "NULL"} " +
                        "${measurements.distanceUnit ?: "NULL"} ${measurements.length ?: "NULL"} " +
                        "${measurements.width ?: "NULL"} ${measurements.height ?: "NULL"}",
                )
            }

            val dbUpdatedMeasurements = dbMeasurements.applyMeasurements(measurements)
            return session.update(dbUpdatedMeasurements)
        }

        fun updateMeasurements(
            session: WriteSession,
            measurementsById: Map<Id<DbCatalogPhysicalMeasurements>, Measurements>,
        ) {
            val dbPhysicalMeasurements = PhysicalMeasurementsQueries.findByIds(
                session = session,
                ids = measurementsById.keys.toList(),
            )
            for (dbPhysicalMeasurement in dbPhysicalMeasurements) {
                update(
                    session = session,
                    dbMeasurements = dbPhysicalMeasurement,
                    measurements = measurementsById.getValue(dbPhysicalMeasurement.id),
                )
            }
        }
    }
}
