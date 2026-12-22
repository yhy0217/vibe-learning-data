package com.faire.shop_integration.link.brand

import com.faire.core.env.FakeEnvModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.shop_integration.link.brand.DbBrandLink.ShopifySellingMethod
import com.faire.tracer.NoopTracerModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class ShopifyProductCaseSizeResolverTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeEnvModule)
            install(ActionScopedRequestInformationModule)
            install(ActionScopedHttpServletRequestModule)
            install(NoopTracerModule)
        }
    }

    @Inject
    private lateinit var resolver: ShopifyProductCaseSizeResolver

    @Test
    fun `returns 1 for UNIT selling method when feature toggle is enabled`() {
        val result = resolver.resolve(
            shopifySellingMethod = ShopifySellingMethod.UNIT,
            faireProductUnitMultiplier = 12L,
            defaultCaseSize = 6L,
        )

        assertThat(result).isEqualTo(1L)
    }

    @Test
    fun `returns unit multiplier for CASE selling method`() {
        val result = resolver.resolve(
            shopifySellingMethod = ShopifySellingMethod.CASE,
            faireProductUnitMultiplier = 12L,
            defaultCaseSize = 6L,
        )

        assertThat(result).isEqualTo(12L)
    }

    @Test
    fun `returns default case size when unit multiplier is null for CASE selling method`() {
        val result = resolver.resolve(
            shopifySellingMethod = ShopifySellingMethod.CASE,
            faireProductUnitMultiplier = null,
            defaultCaseSize = 6L,
        )

        assertThat(result).isEqualTo(6L)
    }

    @Test
    fun `returns unit multiplier for MIXED selling method`() {
        val result = resolver.resolve(
            shopifySellingMethod = ShopifySellingMethod.MIXED,
            faireProductUnitMultiplier = 24L,
            defaultCaseSize = 12L,
        )

        assertThat(result).isEqualTo(24L)
    }

    @Test
    fun `returns default case size when unit multiplier is null for MIXED selling method`() {
        val result = resolver.resolve(
            shopifySellingMethod = ShopifySellingMethod.MIXED,
            faireProductUnitMultiplier = null,
            defaultCaseSize = 8L,
        )

        assertThat(result).isEqualTo(8L)
    }

    @Test
    fun `CASE and MIXED return same value when both have unit multiplier`() {
        val caseResult = resolver.resolve(
            shopifySellingMethod = ShopifySellingMethod.CASE,
            faireProductUnitMultiplier = 15L,
            defaultCaseSize = 10L,
        )

        val mixedResult = resolver.resolve(
            shopifySellingMethod = ShopifySellingMethod.MIXED,
            faireProductUnitMultiplier = 15L,
            defaultCaseSize = 10L,
        )

        assertThat(caseResult).isEqualTo(mixedResult).isEqualTo(15L)
    }
}
