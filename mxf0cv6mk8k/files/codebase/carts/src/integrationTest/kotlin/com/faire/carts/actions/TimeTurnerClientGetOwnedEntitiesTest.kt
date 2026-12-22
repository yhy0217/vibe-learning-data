package com.faire.carts.actions

import com.faire.carts.TestCartsAppModule
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.timeturner.GetOwnedEntitiesRequest
import com.faire.core.timeturner.GrpcTimeTurnerClient
import com.faire.core.timeturner.TimeTurnerClient
import com.squareup.wire.GrpcClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.jetty.JettyService
import okhttp3.OkHttpClient
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class TimeTurnerClientGetOwnedEntitiesTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    // this is acceptable in tests with a constained environment.
    @Suppress("DoNotCallOkHttpClientBuilderDirectly")
    private val httpClient = OkHttpClient.Builder()
        // We need to be able to debug!
        .callTimeout(Duration.ofMinutes(10))
        .build()

    @Inject
    private lateinit var jettyService: JettyService

    private lateinit var timeTurnerClient: TimeTurnerClient

    @BeforeEach
    fun `setup client`() {
        timeTurnerClient = GrpcTimeTurnerClient(
            GrpcClient.Builder()
                .client(httpClient)
                .baseUrl(jettyService.httpServerUrl)
                .build(),
        )
    }

    @Test
    fun `only cart entities are returned`() {
        val ownedEntities = timeTurnerClient.GetOwnedEntities().executeBlocking(GetOwnedEntitiesRequest())

        assertThat(ownedEntities.tableNameToEntityInfo).hasSize(4)
        with(ownedEntities.tableNameToEntityInfo.getValue("carts")) {
            assertThat(dbEntityName).isEqualTo("DbCart")
            assertThat(tokenType).isEqualTo(TokenType.CART.protoType)
            assertThat(columnNameToTableName).hasSize(3)
        }
        with(ownedEntities.tableNameToEntityInfo.getValue("cart_items")) {
            assertThat(dbEntityName).isEqualTo("DbCartItem")
            assertThat(tokenType).isEqualTo(TokenType.CART_ITEM.protoType)
            assertThat(columnNameToTableName).hasSize(8)
        }
        with(ownedEntities.tableNameToEntityInfo.getValue("brand_carts")) {
            assertThat(dbEntityName).isEqualTo("DbBrandCart")
            assertThat(tokenType).isEqualTo(TokenType.BRAND_CART.protoType)
            assertThat(columnNameToTableName).hasSize(2)
        }
        with(ownedEntities.tableNameToEntityInfo.getValue("cart_shipping_cost_estimates")) {
            assertThat(dbEntityName).isEqualTo("DbCartShippingCostEstimate")
            assertThat(tokenType).isEqualTo(TokenType.CART_SHIPPING_COST_ESTIMATE.protoType)
            assertThat(columnNameToTableName).hasSize(2)
        }
    }
}
