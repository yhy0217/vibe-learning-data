package com.faire.shipping.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandOrder
import com.faire.shipments.backend_views.ShippingBrandOrderViewQueries
import com.faire.shipping.TestDb
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingBrandOrderSeeder
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class DbTestShippingBrandOrderPersistenceTest {

    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shippingBrandOrderSeeder: ShippingBrandOrderSeeder

    @Test
    fun `can create a brand order via BrandOrderEvent and load it from the production view`() {
        val brandToken = Token.generate<BRAND>()
        val orderToken = Token.generate<BRAND_ORDER>()

        shippingBrandOrderSeeder.create(
            retailerToken = Token.generate<RETAILER>(),
            token = orderToken,
            brandToken = brandToken,
            state = BrandOrder.State.PROCESSING,
        )

        transactor.callReplicaReadOnly { session ->
            assertThat(session.isCockroachDB()).isEqualTo(TestDb.fromEnv() == TestDb.CRDB)
            val order = ShippingBrandOrderViewQueries.findByToken(session, orderToken)
            assertThat(order.token).isEqualTo(orderToken)
            assertThat(order.brandToken).isEqualTo(brandToken)
            assertThat(order.state).isEqualTo(BrandOrder.State.PROCESSING)
        }
    }

    @Test
    fun `provider auto-generates token when not provided`() {
        val createdToken = shippingBrandOrderSeeder.create(
            retailerToken = Token.generate<RETAILER>(),
        )

        transactor.callReplicaReadOnly { session ->
            val order = ShippingBrandOrderViewQueries.findByToken(session, createdToken)
            assertThat(order.token).isEqualTo(createdToken)
        }
    }
}
