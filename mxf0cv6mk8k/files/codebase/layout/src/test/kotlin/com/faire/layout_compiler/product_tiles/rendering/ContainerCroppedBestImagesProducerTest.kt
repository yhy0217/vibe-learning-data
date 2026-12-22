package com.faire.layout_compiler.product_tiles.rendering

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.applyOrientationCrop
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.proto.data.LeanProductTile.ImageOrientation
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val LANDSCAPE_CONTAINER = "LandscapeRecommender"
private const val PORTRAIT_CONTAINER = "PortraitRecommender"
private const val ORIGINAL_URL = "https://cdn.faire.com/original.jpg"
private const val PIXELS = 200L

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ContainerCroppedBestImagesProducerTest {
    private val producer = ContainerCroppedBestImagesProducer()

    private val productToken = Token.generate<PRODUCT>()
    private val otherProductToken = Token.generate<PRODUCT>()
    private val image = ProductTileData.Image(url = ORIGINAL_URL, width = PIXELS, height = PIXELS)

    @Test
    fun `keeps the tile image in a container that is not portrait and crops it in one that is`() {
        val result = producer.produces(
            containers = listOf(
                container(LANDSCAPE_CONTAINER, listOf(tile(productToken, image))),
                container(PORTRAIT_CONTAINER, listOf(tile(productToken, image))),
            ).associateBy { it.containerKey },
            portraitByContainer = mapOf(ContainerKey(PORTRAIT_CONTAINER) to true),
        )

        assertThat(result).isEqualTo(
            mapOf(
                ContainerKey(LANDSCAPE_CONTAINER) to mapOf(productToken to image),
                ContainerKey(PORTRAIT_CONTAINER) to
                    mapOf(productToken to image.applyOrientationCrop(ImageOrientation.PORTRAIT)),
            ),
        )
    }

    @Test
    fun `skips tiles without a product or an image`() {
        val result = producer.produces(
            containers = listOf(
                container(
                    LANDSCAPE_CONTAINER,
                    listOf(tile(productToken, image), tile(otherProductToken, null), ProductTileData()),
                ),
            ).associateBy { it.containerKey },
            portraitByContainer = mapOf(),
        )

        assertThat(result.getValue(ContainerKey(LANDSCAPE_CONTAINER))).isEqualTo(mapOf(productToken to image))
    }

    private fun container(name: String, tiles: List<ProductTileData>): ProductTileContainerData {
        return ProductTileContainerData(
            containerKey = ContainerKey(name),
            configuration = ContainerConfiguration(productTilePolicy = ProductTilePolicy()),
            productArea = ProductArea.PRODUCT_TILE,
            tiles = tiles,
        )
    }

    private fun tile(productToken: Token<PRODUCT>, bestImage: ProductTileData.Image?): ProductTileData {
        return ProductTileData(
            product = ProductTileData.Product(token = productToken.id, impressionId = "imp_1"),
            bestImage = bestImage,
        )
    }
}
