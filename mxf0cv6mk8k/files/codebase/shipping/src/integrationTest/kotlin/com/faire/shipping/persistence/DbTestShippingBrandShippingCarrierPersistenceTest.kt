package com.faire.shipping.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_CARRIER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.backend_views.BrandShippingCarrierViewQueries
import com.faire.shipping.TestDb
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingBrandShippingCarrierSeeder
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class DbTestShippingBrandShippingCarrierPersistenceTest {

    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shippingBrandShippingCarrierSeeder: ShippingBrandShippingCarrierSeeder

    @Test
    fun `can create a brand shipping carrier via BrandShippingCarrierEvent and load it from the production view`() {
        val brandToken = Token.generate<BRAND>()
        val carrierToken = Token.generate<BRAND_SHIPPING_CARRIER>()

        shippingBrandShippingCarrierSeeder.create(
            brandToken = brandToken,
            shipmentCarrier = ShipmentCarrier.UPS,
            token = carrierToken,
        )

        transactor.callReplicaReadOnly { session ->
            assertThat(session.isCockroachDB()).isEqualTo(TestDb.fromEnv() == TestDb.CRDB)
            val carriers = BrandShippingCarrierViewQueries.getCarriersForBrand(session, brandToken)
            assertThat(carriers).hasSize(1)
            assertThat(carriers.single().token).isEqualTo(carrierToken)
            assertThat(carriers.single().shipmentCarrier).isEqualTo(ShipmentCarrier.UPS)
        }
    }

    @Test
    fun `provider auto-generates token when not provided`() {
        val brandToken = Token.generate<BRAND>()

        val createdToken = shippingBrandShippingCarrierSeeder.create(
            brandToken = brandToken,
            shipmentCarrier = ShipmentCarrier.FEDEX,
        )

        transactor.callReplicaReadOnly { session ->
            val carriers = BrandShippingCarrierViewQueries.getCarriersForBrand(session, brandToken)
            assertThat(carriers.single().token).isEqualTo(createdToken)
        }
    }
}
