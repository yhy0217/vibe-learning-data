package com.faire.shipping.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.MigratingEntityRouter
import com.faire.shipments.backend_views.BrandOrderRoutingKeyResolver
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val BRAND_ORDER_TOKEN = Token.generate<BRAND_ORDER>()
private val BRAND_TOKEN = Token.generate<BRAND>()

@TagProductArea(ProductArea.SHIPPING)
internal class BrandOrderOwnerRouterTest {
    private val migratingEntityRouter = mockk<MigratingEntityRouter>()
    private val brandOrderRoutingKeyResolver = mockk<BrandOrderRoutingKeyResolver>()
    private val brandOrderOwnerRouter = BrandOrderOwnerRouter(migratingEntityRouter, brandOrderRoutingKeyResolver)
    private val routes = mutableListOf<Pair<Any, Any?>>()

    @BeforeEach
    fun setUp() {
        every { migratingEntityRouter.route(MainShippingDbMigrationConfiguration, any()) } answers {
            routes += firstArg<Any>() to secondArg<Any>()
        }
        every { migratingEntityRouter.routeToUnkeyedDatabase(any()) } answers {
            routes += firstArg<Any>() to null
        }
    }

    @Test
    fun `routes by the owning brand when the brand order resolves`() {
        every { brandOrderRoutingKeyResolver.resolveBrandToken(BRAND_ORDER_TOKEN) } returns BRAND_TOKEN

        brandOrderOwnerRouter.routeByBrandOrderOwner(BRAND_ORDER_TOKEN)

        assertThat(routes).containsExactly(MainShippingDbMigrationConfiguration to BRAND_TOKEN)
    }

    @Test
    fun `routes to the unkeyed-lookup database when the brand order does not resolve`() {
        every { brandOrderRoutingKeyResolver.resolveBrandToken(BRAND_ORDER_TOKEN) } returns null

        brandOrderOwnerRouter.routeByBrandOrderOwner(BRAND_ORDER_TOKEN)

        assertThat(routes).containsExactly(MainShippingDbMigrationConfiguration to null)
    }
}
