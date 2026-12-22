package com.faire.layout_compiler.product_tiles.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.ImageCarouselPolicy
import com.faire.layout.product_tiles.policy.MediaPolicy
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout.product_tiles.presentation.ProductTileData.ImageCarouselConfig
import com.faire.layout.product_tiles.presentation.ProductTileData.ResponsiveImageCarouselConfig
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val ENABLED_CONTAINER = ContainerKey("Enabled")
private val DISABLED_CONTAINER = ContainerKey("Disabled")

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ImageCarouselConfigProducerTest {
    private val producer = ImageCarouselConfigProducer()

    @Test
    fun `enables the carousel on mobile and above but not desktop for a container whose policy enables it`() {
        val result = producer.produces(
            mapOf(ENABLED_CONTAINER to container(ENABLED_CONTAINER, ImageCarouselPolicy(enabled = true))),
        )

        assertThat(result.getValue(ENABLED_CONTAINER)).isEqualTo(
            ResponsiveImageCarouselConfig(
                mobileAndAbove = ImageCarouselConfig(enabled = true, loop = false, dots = false, showHint = false),
                desktopAndAbove = ImageCarouselConfig(enabled = false),
            ),
        )
    }

    @Test
    fun `carries the loop and dots of the policy`() {
        val result = producer.produces(
            mapOf(
                ENABLED_CONTAINER to container(
                    ENABLED_CONTAINER,
                    ImageCarouselPolicy(enabled = true, loop = true, dots = true),
                ),
            ),
        )

        assertThat(result.getValue(ENABLED_CONTAINER).mobileAndAbove)
            .isEqualTo(ImageCarouselConfig(enabled = true, loop = true, dots = true, showHint = false))
    }

    @Test
    fun `gives a container whose policy does not enable the carousel no entry`() {
        val result = producer.produces(
            mapOf(
                ENABLED_CONTAINER to container(ENABLED_CONTAINER, ImageCarouselPolicy(enabled = true)),
                DISABLED_CONTAINER to container(DISABLED_CONTAINER, ImageCarouselPolicy()),
            ),
        )

        assertThat(result.keys).containsExactly(ENABLED_CONTAINER)
    }

    private fun container(key: ContainerKey, imageCarousel: ImageCarouselPolicy): ProductTileContainerData {
        return ProductTileContainerData(
            containerKey = key,
            configuration = ContainerConfiguration(
                ProductTilePolicy(media = MediaPolicy(imageCarousel = imageCarousel)),
            ),
            productArea = ProductArea.PRODUCT_TILE,
            tiles = listOf(),
        )
    }
}
