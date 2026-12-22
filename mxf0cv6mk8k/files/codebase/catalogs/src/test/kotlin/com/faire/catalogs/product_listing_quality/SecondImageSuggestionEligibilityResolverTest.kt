package com.faire.catalogs.product_listing_quality

import com.faire.catalogs.product_listing_quality.service.SecondImageSuggestionEligibilityResolver
import com.faire.catalogs.product_listing_quality.service.SecondImageSuggestionEligibilityResolver.Decision
import com.faire.common.TokenType.IMAGE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class SecondImageSuggestionEligibilityResolverTest {
    private val hero = "img_hero".toToken<IMAGE>()
    private val firstNonHero = "img_2".toToken<IMAGE>()
    private val third = "img_3".toToken<IMAGE>()
    private val fourth = "img_4".toToken<IMAGE>()
    private val fifth = "img_5".toToken<IMAGE>()
    private val notOnProduct = "img_x".toToken<IMAGE>()

    // Display order: hero is shown first, firstNonHero second, then the rest.
    private val fiveImages = listOf(hero, firstNonHero, third, fourth, fifth)

    @Test
    fun `returns IMAGE_NOT_ON_PRODUCT when the selected image is not among the product images`() {
        assertThat(
            SecondImageSuggestionEligibilityResolver.resolve(
                orderedImageTokens = fiveImages,
                hasOptionsWithImages = false,
                selectedImageToken = notOnProduct,
                heroImageToken = hero,
            ),
        ).isEqualTo(Decision.IMAGE_NOT_ON_PRODUCT)
    }

    @Test
    fun `returns TOO_FEW_IMAGES when the product has fewer than three images`() {
        assertThat(
            SecondImageSuggestionEligibilityResolver.resolve(
                orderedImageTokens = listOf(hero, firstNonHero),
                hasOptionsWithImages = false,
                selectedImageToken = firstNonHero,
                heroImageToken = hero,
            ),
        ).isEqualTo(Decision.TOO_FEW_IMAGES)
    }

    @Test
    fun `returns APPLY when the product has exactly three images and the selected image is shown third`() {
        assertThat(
            SecondImageSuggestionEligibilityResolver.resolve(
                orderedImageTokens = listOf(hero, firstNonHero, third),
                hasOptionsWithImages = false,
                selectedImageToken = third,
                heroImageToken = hero,
            ),
        ).isEqualTo(Decision.APPLY)
    }

    @Test
    fun `returns APPLY for a product with options that have images even when the image is shown first`() {
        assertThat(
            SecondImageSuggestionEligibilityResolver.resolve(
                orderedImageTokens = fiveImages,
                hasOptionsWithImages = true,
                selectedImageToken = hero,
                heroImageToken = hero,
            ),
        ).isEqualTo(Decision.APPLY)
    }

    @Test
    fun `returns ORDER_UNCHANGED when the selected image is the hero image`() {
        assertThat(
            SecondImageSuggestionEligibilityResolver.resolve(
                orderedImageTokens = fiveImages,
                hasOptionsWithImages = false,
                selectedImageToken = hero,
                heroImageToken = hero,
            ),
        ).isEqualTo(Decision.ORDER_UNCHANGED)
    }

    @Test
    fun `returns ORDER_UNCHANGED when the selected image is the first non-hero image`() {
        assertThat(
            SecondImageSuggestionEligibilityResolver.resolve(
                orderedImageTokens = fiveImages,
                hasOptionsWithImages = false,
                selectedImageToken = firstNonHero,
                heroImageToken = hero,
            ),
        ).isEqualTo(Decision.ORDER_UNCHANGED)
    }

    @Test
    fun `returns APPLY when the selected image is shown third or later`() {
        assertThat(
            SecondImageSuggestionEligibilityResolver.resolve(
                orderedImageTokens = fiveImages,
                hasOptionsWithImages = false,
                selectedImageToken = third,
                heroImageToken = hero,
            ),
        ).isEqualTo(Decision.APPLY)
    }

    @Test
    fun `treats the first image as already shown first when the product has no hero image`() {
        assertThat(
            SecondImageSuggestionEligibilityResolver.resolve(
                orderedImageTokens = fiveImages,
                hasOptionsWithImages = false,
                selectedImageToken = hero,
                heroImageToken = null,
            ),
        ).isEqualTo(Decision.ORDER_UNCHANGED)
    }
}
