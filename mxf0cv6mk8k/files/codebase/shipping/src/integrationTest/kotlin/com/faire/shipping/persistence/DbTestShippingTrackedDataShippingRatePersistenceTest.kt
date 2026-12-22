package com.faire.shipping.persistence

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.TokenType.TRACKED_DATA_SHIPPING_RATE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.TrackedDataShippingRateQueries
import com.faire.shipping.TestDb
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingTrackedDataShippingRateSeeder
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class DbTestShippingTrackedDataShippingRatePersistenceTest {

    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shippingTrackedDataShippingRateSeeder: ShippingTrackedDataShippingRateSeeder

    @Test
    fun `can create a tracked data shipping rate via TrackedDataShippingRateEvent and load it from the production view`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        val rateToken = Token.generate<TRACKED_DATA_SHIPPING_RATE>()

        shippingTrackedDataShippingRateSeeder.create(
            shipmentToken = shipmentToken,
            token = rateToken,
            carrier = ShipmentCarrier.UPS,
        )

        transactor.callReplicaReadOnly { session ->
            assertThat(session.isCockroachDB()).isEqualTo(TestDb.fromEnv() == TestDb.CRDB)
            val rates = TrackedDataShippingRateQueries.findByShipmentToken(session, shipmentToken)
            assertThat(rates).hasSize(1)
            assertThat(rates.single().token).isEqualTo(rateToken)
            assertThat(rates.single().carrier).isEqualTo(ShipmentCarrier.UPS)
        }
    }

    @Test
    fun `provider auto-generates token when not provided`() {
        val shipmentToken = Token.generate<SHIPMENT>()

        val createdToken = shippingTrackedDataShippingRateSeeder.create(shipmentToken = shipmentToken)

        transactor.callReplicaReadOnly { session ->
            val rates = TrackedDataShippingRateQueries.findByShipmentToken(session, shipmentToken)
            assertThat(rates.single().token).isEqualTo(createdToken)
        }
    }
}
