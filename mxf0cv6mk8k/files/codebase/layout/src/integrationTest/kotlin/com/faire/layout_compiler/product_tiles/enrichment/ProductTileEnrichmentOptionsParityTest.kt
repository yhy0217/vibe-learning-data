package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductForEnrichment
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.LayoutRpcProductTileDataWithBrandsProducerGraph
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileEnrichmentOptionsParityTest {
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

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun beforeEach() {
        brand = testSetupHelper.createBrand(initialProductCount = 0)
    }

    @Test
    fun `colors text matches the legacy graph`() {
        val colorProduct = testSetupHelper.createProductForBrand(brand.token, hasColorVariations = true).token
        val plainProduct = testSetupHelper.createProductForBrand(brand.token).token

        val result = retailerUserTesterFactory.create().inSession { optionsDetailsFromBothGraphs(colorProduct, plainProduct) }

        assertThat(result.enriched.getValue(colorProduct)).isEqualTo(ProductTileData.OptionsDetails.Text("2 colors"))
        assertThat(result.enriched[plainProduct]).isNull()
        assertThat(result.enriched).isEqualTo(result.legacy)
    }

    @Test
    fun `options details match the legacy graph for a logged-out web shopper`() {
        val colorProduct = testSetupHelper.createProductForBrand(brand.token, hasColorVariations = true).token

        val result = anonymousUserTesterFactory.create().inSession { optionsDetailsFromBothGraphs(colorProduct) }

        assertThat(result.enriched).isNotEmpty()
        assertThat(result.enriched).isEqualTo(result.legacy)
    }

    private class OptionsDetailsByGraph(
        val legacy: Map<Token<PRODUCT>, ProductTileData.OptionsDetails>,
        val enriched: Map<Token<PRODUCT>, ProductTileData.OptionsDetails>,
    )

    private fun optionsDetailsFromBothGraphs(vararg productTokens: Token<PRODUCT>): OptionsDetailsByGraph {
        val tokens = productTokens.toList()
        val pageProducts = tokens.map { ProductForEnrichment(token = it) }
        val legacy = legacyGraph.produce(
            productTokens = tokens,
            productsByRenderingConfig = mapOf(LegacyRenderingConfig.DISCOVER to tokens),
            retrievalAndRankingDebugInfo = null,
            products = pageProducts,
            displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
        )
        val enriched = enrichmentGraph.produce(
            pageProducts = pageProducts,
            displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
        )
        return OptionsDetailsByGraph(
            legacy = legacy.products.values.single()
                .mapNotNull { tile -> tile.optionsDetails?.let { tile.product!!.token!!.toToken<PRODUCT>() to it } }
                .toMap(),
            enriched = enriched.productTilesByToken
                .mapNotNull { (token, tile) -> tile.optionsDetails?.let { token to it } }
                .toMap(),
        )
    }
}
