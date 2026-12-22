package com.faire.carts.producers

import com.faire.carts.CartRetailerFixture
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService.BrandVolumeDiscountInfo
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import com.faire.test.asserts.containsExactly
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class BrandVolumeDiscountsProducerTest {
    private val volumeBasedDiscountServiceStub = mockk<CoreVolumeBasedDiscountService>()
    private val producer = BrandVolumeDiscountsProducer(volumeBasedDiscountServiceStub)

    private val cartRetailer = CartRetailerFixture.create()
    private val retailerToken = cartRetailer.token

    @Test
    fun `producer returns empty map when no brand tokens exist`() {
        every { volumeBasedDiscountServiceStub.getBrandVolumeDiscountInfos(retailerToken, setOf()) } returns mapOf()

        assertThat(producer.produces(cartRetailer, setOf())).isEmpty()
    }

    @Test
    fun `producer handles mixed scenario with some brands having info and others not`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val brandToken3 = Token.generate<BRAND>()

        val brandVolumeDiscountInfo2 = BrandVolumeDiscountInfo(
            currentYearTier = VolumeBasedDiscountTierEnum.GOLD,
            currentYearVolume = 50000L,
            previousYearTier = VolumeBasedDiscountTierEnum.SILVER,
            previousYearVolume = 30000L,
        )

        every {
            volumeBasedDiscountServiceStub.getBrandVolumeDiscountInfos(
                retailerToken,
                setOf(brandToken1, brandToken2, brandToken3),
            )
        } returns mapOf(
            brandToken1 to null,
            brandToken2 to brandVolumeDiscountInfo2,
            brandToken3 to null,
        )

        assertThat(producer.produces(cartRetailer, setOf(brandToken1, brandToken2, brandToken3))).containsExactly(
            brandToken1 to null,
            brandToken2 to brandVolumeDiscountInfo2,
            brandToken3 to null,
        )
    }
}
