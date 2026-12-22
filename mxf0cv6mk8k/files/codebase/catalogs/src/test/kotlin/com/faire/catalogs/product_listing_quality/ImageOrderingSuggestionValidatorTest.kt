package com.faire.catalogs.product_listing_quality

import com.faire.catalogs.product_listing_quality.service.ImageOrderingSuggestionValidator.Decision
import com.faire.catalogs.product_listing_quality.service.ImageOrderingSuggestionValidator.validate
import com.faire.common.TokenType.IMAGE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ImageOrderingSuggestionValidatorTest {
    private val hero = "img_hero".toToken<IMAGE>()
    private val second = "img_2".toToken<IMAGE>()
    private val third = "img_3".toToken<IMAGE>()
    private val fourth = "img_4".toToken<IMAGE>()
    private val notOnProduct = "img_x".toToken<IMAGE>()

    private val productImages = setOf(hero, second, third, fourth)

    @Test
    fun `returns APPLY when all suggested images belong to the product and none is the hero`() {
        assertThat(
            validate(
                productImageTokens = productImages,
                suggestedImageTokens = listOf(second, third, fourth),
                heroImageToken = hero,
            ),
        ).isEqualTo(Decision.APPLY)
    }

    @Test
    fun `returns APPLY when the product has no hero image`() {
        assertThat(
            validate(
                productImageTokens = productImages,
                suggestedImageTokens = listOf(second, third, fourth),
                heroImageToken = null,
            ),
        ).isEqualTo(Decision.APPLY)
    }

    @Test
    fun `returns DUPLICATE_IMAGES when the same image is suggested for two positions`() {
        assertThat(
            validate(
                productImageTokens = productImages,
                suggestedImageTokens = listOf(second, third, third),
                heroImageToken = hero,
            ),
        ).isEqualTo(Decision.DUPLICATE_IMAGES)
    }

    @Test
    fun `returns IMAGE_NOT_ON_PRODUCT when a suggested image does not belong to the product`() {
        assertThat(
            validate(
                productImageTokens = productImages,
                suggestedImageTokens = listOf(second, third, notOnProduct),
                heroImageToken = hero,
            ),
        ).isEqualTo(Decision.IMAGE_NOT_ON_PRODUCT)
    }

    @Test
    fun `returns HERO_IMAGE_SUGGESTED when one of the suggested images is the hero image`() {
        assertThat(
            validate(
                productImageTokens = productImages,
                suggestedImageTokens = listOf(hero, third, fourth),
                heroImageToken = hero,
            ),
        ).isEqualTo(Decision.HERO_IMAGE_SUGGESTED)
    }
}
