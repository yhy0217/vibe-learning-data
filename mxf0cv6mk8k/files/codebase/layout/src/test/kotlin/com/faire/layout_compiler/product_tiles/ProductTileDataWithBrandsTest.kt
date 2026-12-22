package com.faire.layout_compiler.product_tiles

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LeanProductTilesWithBrands
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.proto.data.LeanProductTile
import com.faire.scope.LegacyRenderingConfig
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileDataWithBrandsTest {
    @Test
    fun `toLeanProductTilesWithBrands converts products per scope and keeps brands`() {
        val brand = LeanProductTile.Brand(token = "b_1", name = "Brand One")
        val productTileDataWithBrands = ProductTileDataWithBrands(
            products = mapOf(
                LegacyRenderingConfig.DISCOVER to listOf(
                    ProductTileData(
                        product = ProductTileData.Product(token = "p_1", name = "Mug", brandToken = "b_1"),
                        caseSizeText = "Case of 6",
                    ),
                    ProductTileData(product = ProductTileData.Product(token = "p_2")),
                ),
                LegacyRenderingConfig.DISCOVER_NEW_ARRIVALS_FOCUS to listOf(),
            ),
            brands = mapOf("b_1" to brand),
        )

        assertThat(productTileDataWithBrands.toLeanProductTilesWithBrands()).isEqualTo(
            LeanProductTilesWithBrands(
                products = mapOf(
                    LegacyRenderingConfig.DISCOVER to listOf(
                        LeanProductTile(
                            product = LeanProductTile.LeanProduct(token = "p_1", name = "Mug", brandToken = "b_1"),
                            caseSizeText = "Case of 6",
                        ),
                        LeanProductTile(product = LeanProductTile.LeanProduct(token = "p_2")),
                    ),
                    LegacyRenderingConfig.DISCOVER_NEW_ARRIVALS_FOCUS to listOf(),
                ),
                brands = mapOf("b_1" to brand),
            ),
        )
    }
}
