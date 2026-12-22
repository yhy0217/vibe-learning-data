package com.faire.shipping.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.ShipWithFaireAvailabilityServicesOverride.CarrierServiceOverride
import com.faire.shipments.ShipWithFaireAvailabilityServicesOverrideQueries
import com.faire.shipments.ship_with_faire.ShipWithFaireAvailabilityServicesOverrideWriter
import com.faire.shipping.TestDb
import com.faire.shipping.TestShippingAppModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class DbTestShippingShipWithFaireAvailabilityServicesOverridePersistenceTest {

    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var writer: ShipWithFaireAvailabilityServicesOverrideWriter

    @Test
    fun `can create an override via the writer and load it from the production view`() {
        val brandToken = Token.generate<BRAND>()

        writer.createAllowedCarrierServiceOverride(
            brandToken = brandToken,
            carrierServiceOverride = CarrierServiceOverride.UPS_2ND_DAY,
        )

        transactor.callReplicaReadOnly { session ->
            assertThat(session.isCockroachDB()).isEqualTo(TestDb.fromEnv() == TestDb.CRDB)
            val overrides = ShipWithFaireAvailabilityServicesOverrideQueries.findActiveByBrandToken(
                session,
                brandToken,
            )
            assertThat(overrides).hasSize(1)
            assertThat(overrides.single().carrierServiceOverride())
                .isEqualTo(CarrierServiceOverride.UPS_2ND_DAY)
        }
    }
}
