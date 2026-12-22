package com.faire.carts.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.carts.BrandCart
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService.BrandVolumeDiscountInfo
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CheckoutSummaryBrandCartsProducerTest {
    private val stringTranslator: StringTranslator = mockk(relaxed = true)
    private val volumeBasedDiscountService: CoreVolumeBasedDiscountService = mockk()
    private val producer = CheckoutSummaryBrandCartsProducer(stringTranslator, volumeBasedDiscountService)

    @Test
    fun `promoLabel is set when brand has volume discount`() {
        val brandToken = Token.generate<BRAND>()
        val brandCart = buildBrandCart(brandToken)
        val discountInfo = BrandVolumeDiscountInfo(
            currentYearTier = VolumeBasedDiscountTierEnum.GOLD,
            currentYearVolume = 50_000_00L,
            previousYearTier = VolumeBasedDiscountTierEnum.SILVER,
            previousYearVolume = 30_000_00L,
        )
        every {
            volumeBasedDiscountService.getEffectiveVolumeBasedDiscountTier(discountInfo, 0L)
        } returns VolumeBasedDiscountTierEnum.GOLD
        every { stringTranslator.get("volume_pricing.search_suggestion.pricing", any<Any>()) } returns "8% off"

        val result = producer.produce(
            brandCarts = listOf(brandCart),
            brandVolumeDiscountInfoByBrandToken = mapOf(brandToken to discountInfo),
        )

        assertThat(result).hasSize(1)
        assertThat(result[0].promoLabel).isNotNull()
        assertThat(result[0].promoLabel!!.text).isEqualTo("8% off")
    }

    @Test
    fun `promoLabel is null when brand has no volume discount info`() {
        val brandToken = Token.generate<BRAND>()
        val brandCart = buildBrandCart(brandToken)

        val result = producer.produce(
            brandCarts = listOf(brandCart),
            brandVolumeDiscountInfoByBrandToken = mapOf(),
        )

        assertThat(result).hasSize(1)
        assertThat(result[0].promoLabel).isNull()
    }

    @Test
    fun `promoLabel is null when volume discount tier is NONE`() {
        val brandToken = Token.generate<BRAND>()
        val brandCart = buildBrandCart(brandToken)
        val discountInfo = BrandVolumeDiscountInfo(
            currentYearTier = VolumeBasedDiscountTierEnum.NONE,
            currentYearVolume = 0L,
            previousYearTier = VolumeBasedDiscountTierEnum.NONE,
            previousYearVolume = 0L,
        )
        every {
            volumeBasedDiscountService.getEffectiveVolumeBasedDiscountTier(discountInfo, 0L)
        } returns VolumeBasedDiscountTierEnum.NONE

        val result = producer.produce(
            brandCarts = listOf(brandCart),
            brandVolumeDiscountInfoByBrandToken = mapOf(brandToken to discountInfo),
        )

        assertThat(result).hasSize(1)
        assertThat(result[0].promoLabel).isNull()
    }

    @Test
    fun `existing brand cart fields are preserved`() {
        val brandToken = Token.generate<BRAND>()
        val brandCart = buildBrandCart(brandToken)

        every {
            volumeBasedDiscountService.getEffectiveVolumeBasedDiscountTier(any(), 0L)
        } returns VolumeBasedDiscountTierEnum.NONE

        val result = producer.produce(
            brandCarts = listOf(brandCart),
            brandVolumeDiscountInfoByBrandToken = mapOf(),
        )

        assertThat(result).hasSize(1)
        assertThat(result[0].brandToken).isEqualTo(brandToken.id)
        assertThat(result[0].state).isEqualTo(BrandCart.State.ACTIVE)
    }

    private fun buildBrandCart(brandToken: Token<BRAND>): BrandCart = BrandCart(
        token = Token.generate<BRAND_CART>().id,
        brandToken = brandToken.id,
        state = BrandCart.State.ACTIVE,
    )
}
