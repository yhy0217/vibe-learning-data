package com.faire.layout.recommendations.sdui

import com.faire.common.UrlFactory
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.TileBatch
import com.faire.proto.data.Tile
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat

object RecommenderProductTileTestFactory {
    fun stubUrlFactory(urlFactoryBuilderProvider: UrlFactory.Builder.Provider): UrlFactory {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns HttpUrl.Builder().scheme("https").host("faire.com").build()
        return urlFactory
    }

    fun recoveredProductBatch(products: List<ProductForEnrichment>): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns products.associateWith { product ->
            brandlessEnrichedProductTile(productToken = product.token.id)
        }
        return batch
    }

    fun assertTileCountWithNoRenderableProductTiles(tiles: List<Tile>, expectedTileCount: Int) {
        assertThat(tiles).hasSize(expectedTileCount).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
        }
    }

    fun assertTilesAreRenderableWithLoggingDataInProductTokenOrder(
        tiles: List<Tile>,
        expectedProductTokens: List<String?>,
    ) {
        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.loggingData).isNotNull()
        }
        assertThat(tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyElementsOf(expectedProductTokens)
    }

    private fun brandlessEnrichedProductTile(productToken: String?): EnrichedProductTile = EnrichedProductTile(
        productTile = ProductTileData(product = ProductTileData.Product(token = productToken)),
        brand = null,
        quickAddProductTile = null,
    )
}
