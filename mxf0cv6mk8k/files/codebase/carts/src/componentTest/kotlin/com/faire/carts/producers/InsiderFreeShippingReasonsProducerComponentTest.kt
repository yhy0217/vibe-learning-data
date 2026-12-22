package com.faire.carts.producers

import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.v2.CartBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.data.Brand
import com.faire.proto.data.FreeShippingReason
import com.faire.proto.data.Retailer
import com.faire.shipments.BrandCartAmounts
import com.faire.shipments.FreeShippingReasonAndInfo
import com.faire.shipments.FreeShippingService
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason as ServiceFreeShippingReason

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class InsiderFreeShippingReasonsProducerComponentTest {
    private val freeShippingService = mockk<FreeShippingService>()

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            bind<FreeShippingService>().toInstance(freeShippingService)
        }
    }

    @Inject
    private lateinit var producer: InsiderFreeShippingReasonsProducer

    private val retailer = Retailer(token = "r_test", country = "USA")

    @Test
    fun `returns SELECT_FREE_SHIPPING when Insider wins`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val cartBrands = mapOf(
            brandToken1 to CartBrandFixture.create(token = brandToken1),
            brandToken2 to CartBrandFixture.create(token = brandToken2),
        )
        val brandStatsByBrandToken = mapOf(
            brandToken1 to BrandStatsFixture.create(brandToken = brandToken1),
            brandToken2 to BrandStatsFixture.create(brandToken = brandToken2),
        )
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(any(), any<Map<Brand, BrandCartAmounts>>(), any())
        } returns mapOf(
            brandToken1 to FreeShippingReasonAndInfo(ServiceFreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING),
            brandToken2 to FreeShippingReasonAndInfo(ServiceFreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING),
        )

        assertThat(producer.produces(retailer, cartBrands, brandStatsByBrandToken, mapOf()))
            .containsEntry(brandToken1, FreeShippingReason.SELECT_FREE_SHIPPING)
            .containsEntry(brandToken2, FreeShippingReason.SELECT_FREE_SHIPPING)
    }

    @Test
    fun `returns empty for non-Insider sources`() {
        val brandToken = Token.generate<BRAND>()
        val cartBrands = mapOf(brandToken to CartBrandFixture.create(token = brandToken))
        val brandStatsByBrandToken = mapOf(brandToken to BrandStatsFixture.create(brandToken = brandToken))
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(any(), any<Map<Brand, BrandCartAmounts>>(), any())
        } returns mapOf(
            brandToken to FreeShippingReasonAndInfo(ServiceFreeShippingReason.BRAND_DISCOUNT),
        )

        assertThat(producer.produces(retailer, cartBrands, brandStatsByBrandToken, mapOf())).isEmpty()
    }

    @Test
    fun `returns empty map when no cart brands provided`() {
        val cartBrands = mapOf<Token<BRAND>, CartBrand>()

        assertThat(producer.produces(retailer, cartBrands, mapOf(), mapOf())).isEmpty()
    }

    @Test
    fun `skips brand when service result is null`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val cartBrands = mapOf(
            brandToken1 to CartBrandFixture.create(token = brandToken1),
            brandToken2 to CartBrandFixture.create(token = brandToken2),
        )
        val brandStatsByBrandToken = mapOf(
            brandToken1 to BrandStatsFixture.create(brandToken = brandToken1),
            brandToken2 to BrandStatsFixture.create(brandToken = brandToken2),
        )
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
    fun `skips excluded Insider free shipping reasons`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val cartBrands = mapOf(
            brandToken1 to CartBrandFixture.create(token = brandToken1),
            brandToken2 to CartBrandFixture.create(token = brandToken2),
        )
        val brandStatsByBrandToken = mapOf(
            brandToken1 to BrandStatsFixture.create(brandToken = brandToken1),
            brandToken2 to BrandStatsFixture.create(brandToken = brandToken2),
        )
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(any(), any<Map<Brand, BrandCartAmounts>>(), any())
        } returns mapOf(
            brandToken1 to FreeShippingReasonAndInfo(
                ServiceFreeShippingReason.INSIDER_MEMBERSHIP_NO_FREE_SHIPPING_WITH_FAIRE_DIRECT,
            ),
            brandToken2 to FreeShippingReasonAndInfo(
                ServiceFreeShippingReason.INSIDER_NOT_ELIGIBLE_FOR_OPENING_ORDER_INCENTIVES,
            ),
        )

        assertThat(producer.produces(retailer, cartBrands, brandStatsByBrandToken, mapOf())).isEmpty()
    }
}
