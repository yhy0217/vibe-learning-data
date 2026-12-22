package com.faire.carts.producers

import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartBrandFixture
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.FreeShippingReason
import com.faire.proto.data.Retailer
import com.faire.shipments.BrandCartAmounts
import com.faire.shipments.FreeShippingReasonAndInfo
import com.faire.shipments.FreeShippingService
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason as ServiceFreeShippingReason

@TagProductArea(ProductArea.CART)
internal class InsiderFreeShippingReasonsProducerTest {
    private val freeShippingService = mockk<FreeShippingService>()
    private val producer = InsiderFreeShippingReasonsProducer(freeShippingService)

    private val brandToken1 = "b_brand1".toToken<BRAND>()
    private val brandToken2 = "b_brand2".toToken<BRAND>()
    private val retailer = Retailer(token = "r_test", country = "USA")
    private val cartBrand1 = CartBrandFixture.create(token = brandToken1)
    private val cartBrand2 = CartBrandFixture.create(token = brandToken2)
    private val cartBrands = mapOf(brandToken1 to cartBrand1, brandToken2 to cartBrand2)
    private val brandStats1 = BrandStatsFixture.create(brandToken = brandToken1)
    private val brandStats2 = BrandStatsFixture.create(brandToken = brandToken2)
    private val brandStatsByBrandToken = mapOf(brandToken1 to brandStats1, brandToken2 to brandStats2)
    private val brandPromoCollectionsByBrand = mapOf(
        brandToken1 to listOf(BrandPromoCollection(token = "bpc_test")),
    )

    @Test
    fun `returns SELECT_FREE_SHIPPING when Insider wins`() {
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(
                any(),
                any<Map<Brand, BrandCartAmounts>>(),
                brandPromoCollectionsByBrand,
            )
        } returns mapOf(
            brandToken1 to FreeShippingReasonAndInfo(ServiceFreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING),
            brandToken2 to FreeShippingReasonAndInfo(ServiceFreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING),
        )

        val result = producer.produces(
            retailer,
            cartBrands,
            brandStatsByBrandToken,
            brandPromoCollectionsByBrand,
        )

        assertThat(result).containsEntry(brandToken1, FreeShippingReason.SELECT_FREE_SHIPPING)
        assertThat(result).containsEntry(brandToken2, FreeShippingReason.SELECT_FREE_SHIPPING)
    }

    @Test
    fun `returns empty for non-Insider sources`() {
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(any(), any<Map<Brand, BrandCartAmounts>>(), any())
        } returns mapOf(
            brandToken1 to FreeShippingReasonAndInfo(ServiceFreeShippingReason.BRAND_DISCOUNT),
            brandToken2 to FreeShippingReasonAndInfo(ServiceFreeShippingReason.BRAND_DISCOUNT),
        )

        val result = producer.produces(retailer, cartBrands, brandStatsByBrandToken, mapOf())

        assertThat(result).isEmpty()
    }

    @Test
    fun `returns empty map when no brands`() {
        val result = producer.produces(retailer, mapOf(), brandStatsByBrandToken, mapOf())

        assertThat(result).isEmpty()
    }

    @Test
    fun `null service result skips brand`() {
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(any(), any<Map<Brand, BrandCartAmounts>>(), any())
        } returns mapOf(
            brandToken1 to FreeShippingReasonAndInfo(ServiceFreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING),
            brandToken2 to null,
        )

        val result = producer.produces(retailer, cartBrands, brandStatsByBrandToken, mapOf())

        assertThat(result).containsEntry(brandToken1, FreeShippingReason.SELECT_FREE_SHIPPING)
        assertThat(result).doesNotContainKey(brandToken2)
    }

    @Test
    fun `skips brand with no brand stats`() {
        val partialStats = mapOf(brandToken1 to brandStats1)
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(any(), any<Map<Brand, BrandCartAmounts>>(), any())
        } returns mapOf(
            brandToken1 to FreeShippingReasonAndInfo(ServiceFreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING),
        )

        val result = producer.produces(retailer, cartBrands, partialStats, mapOf())

        assertThat(result).containsEntry(brandToken1, FreeShippingReason.SELECT_FREE_SHIPPING)
        assertThat(result).doesNotContainKey(brandToken2)
    }
}
