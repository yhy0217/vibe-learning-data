package com.faire.shipping.persistence

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shipments.backend_views.ShippingRetailerQueries
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class DbTestShippingRetailerPersistenceTest {

    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shippingRetailerSeeder: ShippingRetailerSeeder

    @Test
    fun `can create a retailer via RetailerEvent and load it from the production view`() {
        val retailerToken = Token.generate<TokenType.RETAILER>()

        shippingRetailerSeeder.create(token = retailerToken)

        transactor.callReplicaReadOnly { session ->
            val fetchedRetailer = ShippingRetailerQueries.findByToken(session, retailerToken)
            assertThat(fetchedRetailer.token).isEqualTo(retailerToken)
        }
    }

    @Test
    fun `provider auto-generates token when not provided`() {
        val createdToken = shippingRetailerSeeder.create()

        transactor.callReplicaReadOnly { session ->
            val fetchedRetailer = ShippingRetailerQueries.findByToken(session, createdToken)
            assertThat(fetchedRetailer.token).isEqualTo(createdToken)
        }
    }
}
