package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductForEnrichment
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.LayoutRpcProductTileDataWithBrandsProducerGraph
import com.faire.proto.data.Image
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val IMAGE_COUNT = 7
private const val MAX_IMAGES = 5

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileEnrichmentImagesParityTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var legacyGraph: LayoutRpcProductTileDataWithBrandsProducerGraph

    @Inject
    private lateinit var enrichmentGraph: ProductTileEnrichmentProducerGraph

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `images match the legacy graph and images are limited to five`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            images = (1..IMAGE_COUNT).map { image(it) },
        ).token

        val tiles = tilesFromBothGraphs(product)

        assertThat(tiles.enriched.images).hasSize(MAX_IMAGES)
        assertThat(tiles.enriched.bestImage).isNotNull()
        assertThat(tiles.enriched.images).isEqualTo(tiles.legacy.images)
        assertThat(tiles.enriched.bestImage).isEqualTo(tiles.legacy.bestImage)
    }

    private class Tiles(val legacy: ProductTileData, val enriched: ProductTileData)

    private fun image(sequence: Int): Image {
        return Image(
            token = "i_parity_$sequence",
            type = Image.Type.PRODUCT,
            url = "https://cdn.faire.com/products/images/i_parity_$sequence",
            width = 100L,
            height = 100L,
            sequence = sequence.toLong(),
        )
    }

    private fun tilesFromBothGraphs(productToken: Token<PRODUCT>): Tiles {
        val pageProducts = listOf(ProductForEnrichment(token = productToken))
        return retailerUserTesterFactory.create().inSession {
            val legacy = legacyGraph.produce(
                productTokens = listOf(productToken),
                productsByRenderingConfig = mapOf(LegacyRenderingConfig.DISCOVER to listOf(productToken)),
                retrievalAndRankingDebugInfo = null,
                products = pageProducts,
                displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
            )
            val enriched = enrichmentGraph.produce(
                pageProducts = pageProducts,
                displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
            )
            Tiles(
                legacy = legacy.products.values.single().single(),
                enriched = enriched.productTilesByToken.getValue(productToken),
            )
        }
    }
}
