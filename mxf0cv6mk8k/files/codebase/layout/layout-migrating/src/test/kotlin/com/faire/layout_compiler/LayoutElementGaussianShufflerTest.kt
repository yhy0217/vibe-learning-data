package com.faire.layout_compiler

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ConfigurableHomepageImprovedRelevanceShufflingSetting
import com.faire.proto.data.ConfigurableHomepageImprovedRelevanceShufflingSetting.Params
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Type.BRAND_TILE_GRID
import com.faire.proto.data.LayoutElement.Type.CATEGORY_NAV_TILE_CAROUSEL
import com.faire.proto.data.LayoutElement.Type.IN_PAGE_IMAGE
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.proto.data.LayoutElementData
import com.faire.proto.data.ProductToken
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private val NO_SHUFFLE_PARAMS = Params(decayRate = 0.05, standardDeviation = 0.0)
private val SHUFFLE_PARAMS = Params(decayRate = 0.5, standardDeviation = 0.5)

private val NO_SHUFFLE_SETTING = ConfigurableHomepageImprovedRelevanceShufflingSetting(
    productCarousels = NO_SHUFFLE_PARAMS,
    brandCarousels = NO_SHUFFLE_PARAMS,
    categoryCarousels = NO_SHUFFLE_PARAMS,
)

private val SHUFFLE_SETTING = ConfigurableHomepageImprovedRelevanceShufflingSetting(
    productCarousels = SHUFFLE_PARAMS,
    brandCarousels = SHUFFLE_PARAMS,
    categoryCarousels = SHUFFLE_PARAMS,
)

private const val SHUFFLE_ATTEMPTS = 3

private val PRODUCT_TOKENS = listOf("p_1", "p_2", "p_3", "p_4", "p_5", "p_6", "p_7", "p_8", "p_9", "p_10")
private val BRAND_TOKENS = listOf("b_1", "b_2", "b_3", "b_4", "b_5", "b_6", "b_7", "b_8", "b_9", "b_10")
private val CATEGORY_TOKENS = listOf("c1", "c2", "c3", "c4", "c5", "c6", "c7", "c8", "c9", "c10")

@TagProductArea(ProductArea.SDUI)
internal class LayoutElementGaussianShufflerTest {

    @Test
    fun `returns the original element when tokens are not product brand or category tiles`() {
        val layoutElement = LayoutElement(
            type = IN_PAGE_IMAGE,
            tokens = listOf("unknown_1", "unknown_2"),
        )

        assertThat(LayoutElementGaussianShuffler.shuffle(layoutElement, NO_SHUFFLE_SETTING))
            .isSameAs(layoutElement)
    }

    @Test
    fun `preserves product token order when product carousel standard deviation is zero`() {
        val tokens = listOf("p_1", "p_2", "p_3")
        val layoutElement = LayoutElement(
            type = PRODUCT_TILE_CAROUSEL,
            tokens = tokens,
        )

        assertThat(LayoutElementGaussianShuffler.shuffle(layoutElement, NO_SHUFFLE_SETTING).tokens)
            .containsExactlyElementsOf(tokens)
    }

    @Test
    fun `preserves brand token order when brand carousel standard deviation is zero`() {
        val tokens = listOf("b_1", "b_2", "b_3")
        val layoutElement = LayoutElement(
            type = BRAND_TILE_GRID,
            tokens = tokens,
        )

        assertThat(LayoutElementGaussianShuffler.shuffle(layoutElement, NO_SHUFFLE_SETTING).tokens)
            .containsExactlyElementsOf(tokens)
    }

    @Test
    fun `preserves category token order when category carousel standard deviation is zero`() {
        val tokens = listOf("c1", "c2", "c3")
        val layoutElement = LayoutElement(
            type = CATEGORY_NAV_TILE_CAROUSEL,
            tokens = tokens,
        )

        assertThat(LayoutElementGaussianShuffler.shuffle(layoutElement, NO_SHUFFLE_SETTING).tokens)
            .containsExactlyElementsOf(tokens)
    }

    @Test
    fun `preserves layout element order when shuffling is zero`() {
        val tokens = listOf("p_1", "p_2", "p_3")
        val layoutElementData = listOf(
            LayoutElementData(productToken = ProductToken(productToken = "p_1")),
            LayoutElementData(productToken = ProductToken(productToken = "p_2")),
            LayoutElementData(productToken = ProductToken(productToken = "p_3")),
        )
        val layoutElement = LayoutElement(
            type = PRODUCT_TILE_CAROUSEL,
            tokens = tokens,
            layoutElementData = layoutElementData,
        )

        val shuffled = LayoutElementGaussianShuffler.shuffle(layoutElement, NO_SHUFFLE_SETTING)

        assertThat(shuffled.tokens).containsExactlyElementsOf(tokens)
        assertThat(shuffled.layoutElementData).containsExactlyElementsOf(layoutElementData)
    }

    @Test
    fun `changes product token order when shuffling is enabled`() {
        val tokens = PRODUCT_TOKENS
        val layoutElement = LayoutElement(
            type = PRODUCT_TILE_CAROUSEL,
            tokens = tokens,
        )

        // Shuffle multiple times and check that at least one has a different order, to reduce the odds that the order randomly gets shuffled to match the original order.
        val shuffledOrders = List(SHUFFLE_ATTEMPTS) {
            LayoutElementGaussianShuffler.shuffle(layoutElement, SHUFFLE_SETTING).tokens
        }
        assertContainsSameElementsWithAtLeastOneReordered(tokens, shuffledOrders)
    }

    @Test
    fun `changes layout element data order when shuffling is enabled`() {
        val layoutElementData = PRODUCT_TOKENS.map { token ->
            LayoutElementData(productToken = ProductToken(productToken = token))
        }
        val layoutElement = LayoutElement(
            type = PRODUCT_TILE_CAROUSEL,
            tokens = PRODUCT_TOKENS,
            layoutElementData = layoutElementData,
        )

        // Shuffle multiple times and check that at least one has a different order, to reduce the odds that the order randomly gets shuffled to match the original order.
        val shuffledOrders = List(SHUFFLE_ATTEMPTS) {
            val shuffled = LayoutElementGaussianShuffler.shuffle(layoutElement, SHUFFLE_SETTING)
            assertThat(shuffled.tokens).containsExactlyElementsOf(PRODUCT_TOKENS)
            shuffled.layoutElementData
        }
        assertContainsSameElementsWithAtLeastOneReordered(layoutElementData, shuffledOrders)
    }

    @Test
    fun `changes brand token order when shuffling is enabled`() {
        val tokens = BRAND_TOKENS
        val layoutElement = LayoutElement(
            type = BRAND_TILE_GRID,
            tokens = tokens,
        )

        // Shuffle multiple times and check that at least one has a different order, to reduce the odds that the order randomly gets shuffled to match the original order.
        val shuffledOrders = List(SHUFFLE_ATTEMPTS) {
            LayoutElementGaussianShuffler.shuffle(layoutElement, SHUFFLE_SETTING).tokens
        }
        assertContainsSameElementsWithAtLeastOneReordered(tokens, shuffledOrders)
    }

    @Test
    fun `changes category token order when shuffling is enabled`() {
        val tokens = CATEGORY_TOKENS
        val layoutElement = LayoutElement(
            type = CATEGORY_NAV_TILE_CAROUSEL,
            tokens = tokens,
        )

        // Shuffle multiple times and check that at least one has a different order, to reduce the odds that the order randomly gets shuffled to match the original order.
        val shuffledOrders = List(SHUFFLE_ATTEMPTS) {
            LayoutElementGaussianShuffler.shuffle(layoutElement, SHUFFLE_SETTING).tokens
        }
        assertContainsSameElementsWithAtLeastOneReordered(tokens, shuffledOrders)
    }
}

/** Assert that at least one of the lists has a different order from the original.
 *  This reduces the odds of test flakes from list orders being identical due to random chance.
 */
private fun <T> assertContainsSameElementsWithAtLeastOneReordered(
    original: List<T>,
    shuffledOrders: List<List<T>>,
) {
    for (shuffled in shuffledOrders) {
        assertThat(shuffled).containsExactlyInAnyOrderElementsOf(original)
    }
    assertThat(shuffledOrders).anySatisfy { shuffled ->
        assertThatThrownBy { assertThat(shuffled).containsExactlyElementsOf(original) }
            .isInstanceOf(AssertionError::class.java)
    }
}
