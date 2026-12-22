package com.faire.layout_compiler.product_tiles.adapters

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LeanProductTilesWithBrands
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.ProductTileDataWithBrands
import com.faire.proto.data.LeanProductTile
import com.faire.scope.LegacyRenderingConfig
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class LeanProductTilesWithBrandsFromProductTileDataProducerTest {
    private val producer = LeanProductTilesWithBrandsFromProductTileDataProducer()

    @Test
    fun `converts product tile data with brands to lean product tiles with brands`() {
        val brand = LeanProductTile.Brand(token = "b_1", name = "Brand One")

        val result = producer.produce(
            ProductTileDataWithBrands(
                products = mapOf(
                    LegacyRenderingConfig.DISCOVER to listOf(
                        ProductTileData(product = ProductTileData.Product(token = "p_1", brandToken = "b_1")),
                    ),
                ),
                brands = mapOf("b_1" to brand),
            ),
        )

        assertThat(result).isEqualTo(
            LeanProductTilesWithBrands(
                products = mapOf(
                    LegacyRenderingConfig.DISCOVER to listOf(
                        LeanProductTile(product = LeanProductTile.LeanProduct(token = "p_1", brandToken = "b_1")),
                    ),
                ),
                brands = mapOf("b_1" to brand),
            ),
        )
    }
}
