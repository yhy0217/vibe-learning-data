package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductForEnrichment
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.LayoutRpcProductTileDataWithBrandsProducerGraph
import com.faire.proto.data.MediaAssetOverride
import com.faire.proto.data.MediaAssetOverride.MediaAssetFormat
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val MISSING_VIDEO_MESSAGE = "No playable video for products marked as video tiles"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileEnrichmentMediaOverrideParityTest {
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
    fun `slideshow product matches the legacy graph`() {
        val tiles = tilesFromBothGraphs(MediaAssetFormat.AUTOPLAY_SLIDESHOW)

        assertThat(tiles.enriched.slideshow).isNotNull()
        assertThat(tiles.enriched.slideshow).isEqualTo(tiles.legacy.slideshow)
        assertThat(tiles.enriched.bestVideo).isNull()
    }

    @Test
    fun `video product without a playable url falls back to the static image like the legacy graph`() {
        val tiles = tilesFromBothGraphs(MediaAssetFormat.AUTOPLAY_VIDEO)

        assertThat(tiles.enriched.bestVideo).isNull()
        assertThat(tiles.enriched.bestVideo).isEqualTo(tiles.legacy.bestVideo)
        assertThat(tiles.enriched.bestImage).isEqualTo(tiles.legacy.bestImage)
        assertThat(TestErrorAppender.takeLastEntriesContaining { it.message.contains(MISSING_VIDEO_MESSAGE) })
            .isNotEmpty()
    }

    @Test
    fun `unmarked product has no video or slideshow`() {
        val tiles = tilesFromBothGraphs(format = null)

        assertThat(tiles.enriched.bestVideo).isNull()
        assertThat(tiles.enriched.slideshow).isNull()
        assertThat(tiles.legacy.slideshow).isNull()
    }

    private class Tiles(val legacy: ProductTileData, val enriched: ProductTileData)

    private fun tilesFromBothGraphs(format: MediaAssetFormat?): Tiles {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val productToken: Token<PRODUCT> = testSetupHelper.createProductForBrand(brand.token).token
        val pageProducts = listOf(
            ProductForEnrichment(token = productToken, mediaAssetOverride = format?.let { MediaAssetOverride(format = it) }),
        )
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
