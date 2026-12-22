package com.faire.layout.server_driven_ui_page_composers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LeanProductTilesWithBrands
import com.faire.layout.ProductForEnrichment
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.LayoutRpcLeanProductTileAdapter
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.RankingCandidateDebugInfo
import com.faire.proto.data.RankingCandidateDebugStepInfo
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.proto.data.RetrievalDebugInfo
import com.faire.proto.data.RetrievalSourceInfo
import com.faire.proto.data.RetrievalSourcesInfoPerProduct
import com.faire.scope.LegacyRenderingConfig
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH)
internal class LayoutGridLayoutElementFromProductsTest {
    private val layoutRpcLeanProductTileAdapter = mockk<LayoutRpcLeanProductTileAdapter>()
    private val layoutGridLayoutElementFromProducts = LayoutGridLayoutElementFromProducts(
        layoutRpcLeanProductTileAdapter = layoutRpcLeanProductTileAdapter,
    )

    @Test
    fun `attaches debug by product identity when enrichment drops and reorders tiles`() {
        val products = listOf(product("p1"), product("p2"), product("p3"))
        stubTiles(listOf(tile("p3"), tile("p2")))

        val layoutElement = layoutGridLayoutElementFromProducts.getLayoutElement(
            retailerToken = Token.generate<RETAILER>(),
            categoryPageIdentifier = "home_living",
            retrievalAndRankingDebugInfo = debugInfo(listOf("p1", "p2", "p3")),
            requestId = "request-1",
            products = products,
            renderingConfig = LegacyRenderingConfig.DISCOVER,
            settingsToAssignOnGridView = setOf(),
            filterKeys = listOf(),
        )

        assertThat(productTokens(layoutElement)).containsExactly("p3", "p2")
        assertThat(debugNamedQueries(layoutElement)).containsExactly("p3", "p2")
        assertThat(debugRankingNames(layoutElement)).containsExactly("p3", "p2")
    }

    @Test
    fun `attaches debug using the original product key when enrichment generates a new impression id`() {
        val products = listOf(product("p1", impressionId = null), product("p2", impressionId = null))
        stubTiles(
            listOf(
                tile("p2", impressionId = "generated-p2"),
                tile("p1", impressionId = "generated-p1"),
            ),
        )

        val layoutElement = layoutGridLayoutElementFromProducts.getLayoutElement(
            retailerToken = Token.generate<RETAILER>(),
            categoryPageIdentifier = "home_living",
            retrievalAndRankingDebugInfo = debugInfo(listOf("p1", "p2")),
            requestId = "request-1",
            products = products,
            renderingConfig = LegacyRenderingConfig.DISCOVER,
            settingsToAssignOnGridView = setOf(),
            filterKeys = listOf(),
        )

        assertThat(productTokens(layoutElement)).containsExactly("p2", "p1")
        assertThat(debugNamedQueries(layoutElement)).containsExactly("p2", "p1")
    }

    private fun stubTiles(tiles: List<LeanProductTile>) {
        every {
            layoutRpcLeanProductTileAdapter.toLeanProductTiles(
                products = any(),
                renderingConfig = LegacyRenderingConfig.DISCOVER,
                renderingConfigContext = any(),
                displayPage = ComponentDisplayPage.CATEGORY_PAGE,
            )
        } returns LeanProductTilesWithBrands(
            products = mapOf(LegacyRenderingConfig.DISCOVER to tiles),
            brands = mapOf(),
        )
    }

    private fun product(token: String, impressionId: String? = token): ProductForEnrichment {
        return ProductForEnrichment(
            token = token.toToken<PRODUCT>(),
            impressionId = impressionId,
        )
    }

    private fun tile(token: String, impressionId: String = token): LeanProductTile {
        return LeanProductTile(
            product = LeanProductTile.LeanProduct(
                token = token,
                impressionId = impressionId,
            ),
        )
    }

    private fun debugInfo(keys: List<String>): RetrievalAndRankingDebugInfo {
        return RetrievalAndRankingDebugInfo(
            retrievalDebugInfo = RetrievalDebugInfo(
                orderedSourcesInfo = keys.map { key ->
                    RetrievalSourcesInfoPerProduct(selectedSource = RetrievalSourceInfo(namedQuery = key))
                },
            ),
            rankingDebugInfoForProducts = keys.map { key ->
                RankingCandidateDebugInfo(steps = listOf(RankingCandidateDebugStepInfo(name = key)))
            },
        )
    }

    private fun productTokens(layoutElement: LayoutElement): List<String?> {
        return layoutElement.layoutElementData.map { data ->
            data.leanProductWithBrandTile!!.product!!.product!!.token
        }
    }

    private fun debugNamedQueries(layoutElement: LayoutElement): List<String?> {
        return layoutElement.layoutElementData.map { data ->
            data.leanProductWithBrandTile!!.product!!.retrievalAndRankingDebugInfo!!
                .retrievalDebugInfo!!.selectedSource!!.namedQuery
        }
    }

    private fun debugRankingNames(layoutElement: LayoutElement): List<String?> {
        return layoutElement.layoutElementData.map { data ->
            data.leanProductWithBrandTile!!.product!!.retrievalAndRankingDebugInfo!!
                .rankingDebugInfo!!.steps.single().name
        }
    }
}
