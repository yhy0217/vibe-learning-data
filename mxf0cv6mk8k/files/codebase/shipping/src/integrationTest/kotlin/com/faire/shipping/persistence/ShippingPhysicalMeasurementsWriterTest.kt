package com.faire.shipping.persistence

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.ShipmentDataSourceEnum.ShipmentDataSource
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.shipments.ShipmentPhysicalMeasurementsQueries
import com.faire.shipments.physical_measurements.ShippingPhysicalMeasurementsWriter
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingPhysicalMeasurementsWriterTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var physicalMeasurementsWriter: ShippingPhysicalMeasurementsWriter

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Test
    fun `writer creates physical measurements and links them to the shipment`() {
        val measurements = Measurements(
            massUnit = MassUnit.POUNDS,
            weight = 12.5,
            distanceUnit = DistanceUnit.INCHES,
            length = 10.0,
            width = 8.0,
            height = 6.0,
        )

        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(session)
            physicalMeasurementsWriter.create(
                session = session,
                measurements = measurements,
                dbShipment = dbShipment,
                source = ShipmentDataSource.FAIRE,
            )
            dbShipment.token
        }

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)

            val physicalMeasurements = dbShipment.physicalMeasurements!!
            with(physicalMeasurements) {
                assertThat(weight?.weightValue).isEqualTo(12.5)
                assertThat(weight?.weightUnit).isEqualTo(MassUnit.POUNDS)
                assertThat(dimension?.length).isEqualTo(10.0)
                assertThat(dimension?.width).isEqualTo(8.0)
                assertThat(dimension?.height).isEqualTo(6.0)
                assertThat(dimension?.unit).isEqualTo(DistanceUnit.INCHES)
            }

            val links = ShipmentPhysicalMeasurementsQueries.findByShipmentToken(session, shipmentToken)
            assertThat(links).hasSize(1)
            assertThat(links.single().source).isEqualTo(ShipmentDataSource.FAIRE)
            assertThat(links.single().physicalMeasurements.id).isEqualTo(physicalMeasurements.id)
        }
    }

    @Test
    fun `writer returns null and creates no entities when measurements is null`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(session)
            val result = physicalMeasurementsWriter.create(
                session = session,
                measurements = null,
                dbShipment = dbShipment,
                source = ShipmentDataSource.FAIRE,
            )
            assertThat(result).isNull()
            dbShipment.token
        }

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.physicalMeasurements).isNull()
            assertThat(ShipmentPhysicalMeasurementsQueries.findByShipmentToken(session, shipmentToken)).isEmpty()
        }
    }
}
