package com.faire.shipping.shipments.actions

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.ShipmentDataSourceEnum.ShipmentDataSource
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.shipments.physical_measurements.ShippingPhysicalMeasurementsWriter
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.proto.GetShipmentMeasurementsRpcRequest
import com.faire.shipping.proto.GetShipmentMeasurementsRpcResponse
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class GetShipmentMeasurementsRPCActionTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var action: GetShipmentMeasurementsRPCAction

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var physicalMeasurementsWriter: ShippingPhysicalMeasurementsWriter

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = shippingBrandSeeder.create()
    }

    @Test
    fun `weight-only carrier row is not treated as carrier-sourced`() {
        val shipmentToken = seedShipmentWithMeasurements(
            measurements = Measurements(weight = 5.0, massUnit = MassUnit.POUNDS),
            source = ShipmentDataSource.FEDEX_TRACK_API,
        )

        val response = getShipmentMeasurements(listOf(shipmentToken.id))

        val shipmentMeasurements = response.shipmentMeasurements.single()
        with(shipmentMeasurements) {
            assertThat(this.shipmentToken).isEqualTo(shipmentToken.id)
            assertThat(latestMeasurementsSource).isEqualTo(ShipmentDataSource.FEDEX_TRACK_API)
            assertThat(hasCarrierSourcedMeasurements).isFalse()
        }
        with(shipmentMeasurements.measurements!!) {
            assertThat(weight).isEqualTo(5.0)
            assertThat(massUnit).isEqualTo(MassUnit.POUNDS)
            assertThat(length).isNull()
            assertThat(width).isNull()
            assertThat(height).isNull()
        }
    }

    @Test
    fun `newer faire row updates latest source but keeps carrier-sourced when older carrier row is complete`() {
        val shipmentToken = seedShipmentWithMeasurements(
            measurements = Measurements(
                weight = 5.0,
                massUnit = MassUnit.POUNDS,
                length = 12.0,
                width = 8.0,
                height = 6.0,
                distanceUnit = DistanceUnit.INCHES,
            ),
            source = ShipmentDataSource.FEDEX_TRACK_API,
        )

        clock.advance(1, TimeUnit.HOURS)

        transactor.callPrimary { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            physicalMeasurementsWriter.create(
                session = session,
                measurements = Measurements(
                    weight = 9.0,
                    massUnit = MassUnit.POUNDS,
                    length = 10.0,
                    width = 7.0,
                    height = 5.0,
                    distanceUnit = DistanceUnit.INCHES,
                ),
                dbShipment = dbShipment,
                source = ShipmentDataSource.FAIRE,
            )
        }

        val response = getShipmentMeasurements(listOf(shipmentToken.id))

        val shipmentMeasurements = response.shipmentMeasurements.single()
        with(shipmentMeasurements) {
            assertThat(this.shipmentToken).isEqualTo(shipmentToken.id)
            assertThat(latestMeasurementsSource).isEqualTo(ShipmentDataSource.FAIRE)
            assertThat(hasCarrierSourcedMeasurements).isTrue()
        }
        with(shipmentMeasurements.measurements!!) {
            assertThat(weight).isEqualTo(9.0)
            assertThat(length).isEqualTo(10.0)
            assertThat(width).isEqualTo(7.0)
            assertThat(height).isEqualTo(5.0)
        }
    }

    @Test
    fun `returns measurements for multiple shipments in one request`() {
        val incompleteCarrierToken = seedShipmentWithMeasurements(
            measurements = Measurements(weight = 5.0, massUnit = MassUnit.POUNDS),
            source = ShipmentDataSource.FEDEX_TRACK_API,
        )
        val completeCarrierToken = seedShipmentWithMeasurements(
            measurements = Measurements(
                weight = 8.0,
                massUnit = MassUnit.POUNDS,
                length = 11.0,
                width = 9.0,
                height = 4.0,
                distanceUnit = DistanceUnit.INCHES,
            ),
            source = ShipmentDataSource.FEDEX_TRACK_API,
        )

        val response = getShipmentMeasurements(
            listOf(incompleteCarrierToken.id, completeCarrierToken.id),
        )

        assertThat(response.shipmentMeasurements).hasSize(2)
        val byToken = response.shipmentMeasurements.associateBy { it.shipmentToken }

        with(byToken.getValue(incompleteCarrierToken.id)) {
            assertThat(latestMeasurementsSource).isEqualTo(ShipmentDataSource.FEDEX_TRACK_API)
            assertThat(hasCarrierSourcedMeasurements).isFalse()
        }
        val completeCarrierMeasurements = byToken.getValue(completeCarrierToken.id)
        with(completeCarrierMeasurements) {
            assertThat(latestMeasurementsSource).isEqualTo(ShipmentDataSource.FEDEX_TRACK_API)
            assertThat(hasCarrierSourcedMeasurements).isTrue()
        }
        with(completeCarrierMeasurements.measurements!!) {
            assertThat(weight).isEqualTo(8.0)
            assertThat(length).isEqualTo(11.0)
        }
    }

    private fun seedShipmentWithMeasurements(
        measurements: Measurements,
        source: ShipmentDataSource,
    ): Token<SHIPMENT> {
        return transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(session = session)
            dbShipment.setOwningEntity(brandToken)
            session.update(dbShipment)
            physicalMeasurementsWriter.create(
                session = session,
                measurements = measurements,
                dbShipment = dbShipment,
                source = source,
            )
            dbShipment.token
        }
    }

    private fun getShipmentMeasurements(shipmentTokens: List<String>): GetShipmentMeasurementsRpcResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            action.GetShipmentMeasurements(GetShipmentMeasurementsRpcRequest(shipmentTokens = shipmentTokens))
        }
}
