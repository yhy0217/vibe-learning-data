package com.faire.layout_compiler.product_tiles.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.SearchContainerVerticalImageChecker
import com.faire.layout.LayoutSearchSuggestionSettings
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.MediaAspectRatio
import com.faire.layout.product_tiles.policy.MediaPolicy
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.proto.data.Image
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CONTAINER = "Recommender"
private const val CACHE_KEY = "cache_key"
private const val PAGE_NUMBER = 2L
private const val THRESHOLD_PERCENTAGE = 70.0
private const val URL = "https://cdn.faire.com/images/vertical.jpg"
private const val WIDTH = 100L
private const val HEIGHT = 200L

private val CONTEXT = AdaptivePortraitContext(cacheKey = CACHE_KEY, pageNumber = PAGE_NUMBER)

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ContainerPortraitProducerTest {
    private val checker = mockk<SearchContainerVerticalImageChecker>()
    private val settings = mockk<Settings> {
        every { get(LayoutSearchSuggestionSettings.VERTICAL_TILES_THRESHOLD_PERCENTAGE) } returns THRESHOLD_PERCENTAGE
    }
    private val producer = ContainerPortraitProducer(checker, settings)

    @Test
    fun `is portrait when the policy forces portrait`() {
        assertThat(isPortrait(container(MediaAspectRatio.PORTRAIT), CONTEXT)).isTrue()
    }

    @Test
    fun `is not portrait when the policy forces square or has no override`() {
        assertThat(isPortrait(container(MediaAspectRatio.SQUARE), CONTEXT)).isFalse()
        assertThat(isPortrait(container(MediaAspectRatio.DEFAULT), CONTEXT)).isFalse()
    }

    @Test
    fun `is portrait in an adaptive container when the checker accepts its best images`() {
        every {
            checker.shouldShowVerticalImages(
                cacheKey = "$CACHE_KEY:$CONTAINER",
                pageNumber = PAGE_NUMBER,
                images = listOf(Image(url = URL, width = WIDTH, height = HEIGHT)),
                thresholdPercentage = THRESHOLD_PERCENTAGE,
                container = SearchContainerVerticalImageChecker.Container.MAIN,
            )
        } returns true

        assertThat(isPortrait(container(MediaAspectRatio.ADAPTIVE_PORTRAIT), CONTEXT)).isTrue()
    }

    @Test
    fun `is not portrait in an adaptive container when the checker rejects its best images`() {
        every { checker.shouldShowVerticalImages(any(), any(), any(), any(), any()) } returns false

        assertThat(isPortrait(container(MediaAspectRatio.ADAPTIVE_PORTRAIT), CONTEXT)).isFalse()
    }

    @Test
    fun `is not portrait in an adaptive container without a context or tiles, without checking images`() {
        assertThat(isPortrait(container(MediaAspectRatio.ADAPTIVE_PORTRAIT), null)).isFalse()
        assertThat(isPortrait(container(MediaAspectRatio.ADAPTIVE_PORTRAIT, tiles = listOf()), CONTEXT))
            .isFalse()
        verify(exactly = 0) { checker.shouldShowVerticalImages(any(), any(), any(), any(), any()) }
    }

    private fun isPortrait(container: ProductTileContainerData, context: AdaptivePortraitContext?): Boolean {
        return producer.produces(mapOf(container.containerKey to container), context).getValue(container.containerKey)
    }

    private fun container(
        aspectRatio: MediaAspectRatio,
        tiles: List<ProductTileData> = listOf(
            ProductTileData(bestImage = ProductTileData.Image(url = URL, width = WIDTH, height = HEIGHT)),
        ),
    ): ProductTileContainerData = ProductTileContainerData(
        containerKey = ContainerKey(CONTAINER),
        configuration = ContainerConfiguration(
            productTilePolicy = ProductTilePolicy(media = MediaPolicy(aspectRatio = aspectRatio)),
        ),
        productArea = ProductArea.PRODUCT_TILE,
        tiles = tiles,
    )
}
