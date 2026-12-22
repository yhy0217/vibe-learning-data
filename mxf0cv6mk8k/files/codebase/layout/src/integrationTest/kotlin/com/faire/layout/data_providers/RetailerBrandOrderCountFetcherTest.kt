package com.faire.layout.data_providers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.data.BrandOrder
import com.google.inject.Module
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
@MiskTest(startService = true)
internal class RetailerBrandOrderCountFetcherTest {
    @MiskTestModule
    val module: Module = TestLayoutAppModule()

    @Inject
    private lateinit var fetcher: RetailerBrandOrderCountFetcher

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `getOrderCounts returns order counts for specific retailer`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandTokens = (1..3).map { Token.generate<BRAND>() }

        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandTokens[0],
            state = BrandOrder.State.DELIVERED,
        )
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandTokens[0],
            state = BrandOrder.State.SHIPPED,
        )

        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandTokens[1],
            state = BrandOrder.State.PROCESSING,
        )

        val result = fetcher.getOrderCounts(
            retailerToken = retailerToken,
            brandTokens = brandTokens.toSet(),
        )

        assertThat(result).isEqualTo(
            mapOf(
                brandTokens[0] to 2L,
                brandTokens[1] to 1L,
            ),
        )
    }

    @Test
    fun `getOrderCounts only counts orders in PAST_BRAND_CONTACTED_STATES`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()

        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = BrandOrder.State.BRAND_CONTACTED,
        )
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = BrandOrder.State.DELIVERED,
        )

        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = BrandOrder.State.NEW,
        )
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = BrandOrder.State.CANCELED,
        )

        val result = fetcher.getOrderCounts(
            retailerToken = retailerToken,
            brandTokens = setOf(brandToken),
        )

        assertThat(result).isEqualTo(
            mapOf(brandToken to 2L),
        )
    }

    @Test
    fun `getOrderCounts does not count other retailers orders`() {
        val retailer1 = Token.generate<RETAILER>()
        val retailer2 = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()

        testSetupHelper.createBrandOrder(
            retailerToken = retailer1,
            brandToken = brandToken,
            state = BrandOrder.State.DELIVERED,
        )
        testSetupHelper.createBrandOrder(
            retailerToken = retailer1,
            brandToken = brandToken,
            state = BrandOrder.State.SHIPPED,
        )

        testSetupHelper.createBrandOrder(
            retailerToken = retailer2,
            brandToken = brandToken,
            state = BrandOrder.State.DELIVERED,
        )

        val result = fetcher.getOrderCounts(
            retailerToken = retailer1,
            brandTokens = setOf(brandToken),
        )

        assertThat(result).isEqualTo(
            mapOf(brandToken to 2L),
        )
    }

    @Test
    fun `getOrderCounts returns empty map when no matching orders`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()

        val result = fetcher.getOrderCounts(
            retailerToken = retailerToken,
            brandTokens = setOf(brandToken),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `getOrderCounts returns empty map when brandTokens is empty`() {
        val retailerToken = Token.generate<RETAILER>()

        val result = fetcher.getOrderCounts(
            retailerToken = retailerToken,
            brandTokens = setOf(),
        )

        assertThat(result).isEmpty()
    }
}
