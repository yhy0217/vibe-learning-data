package com.faire.layout.tiles

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LeanProductTilesWithBrands
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.LayoutRpcLeanProductTileAdapter
import com.faire.proto.data.LeanProductTile
import com.faire.scope.LegacyRenderingConfig
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class TileServiceTest {
    private val layoutRpcLeanProductTileAdapter = mockk<LayoutRpcLeanProductTileAdapter>()
    private val tileService = TileService(
        impressionsRecorder = mockk(relaxed = true),
        layoutRpcLeanProductTileAdapter = layoutRpcLeanProductTileAdapter,
        layoutBrandTileAdapter = mockk(),
        wireCache = mockk(),
        restrictedProductRuleFactory = mockk(),
        sessionDataProvider = mockk(),
        currentSessionInfoProvider = mockk(),
        recommendableBrandsFilter = mockk(),
        retailerZipCodeProtector = mockk(),
    )

    @Test
    fun `a repeated product token keeps the position of its first occurrence`() {
        val first = productToken()
        val second = productToken()
        stubTilesInAdapterOrder(listOf(second, first))

        val results = tileService.fetchLeanProductTilesWithoutImpressionRecording(
            productTokens = listOf(first, second, first),
            displayPage = ComponentDisplayPage.BRAND_PAGE,
        )

        assertThat(results.productTiles.map { it.product!!.token }).containsExactly(first, second)
    }

    private fun stubTilesInAdapterOrder(productTokens: List<String>) {
        every {
            layoutRpcLeanProductTileAdapter.toLeanProductTiles(
                products = any(),
                renderingConfig = LegacyRenderingConfig.NO_ELIGIBLE_BADGES,
                renderingConfigContext = any(),
                retrievalAndRankingDebugInfo = any(),
                displayPage = ComponentDisplayPage.BRAND_PAGE,
                providedLayoutEntities = any(),
            )
        } returns LeanProductTilesWithBrands(
            products = mapOf(LegacyRenderingConfig.NO_ELIGIBLE_BADGES to productTokens.map(::tile)),
            brands = mapOf(),
        )
    }

    private fun tile(productToken: String): LeanProductTile {
        return LeanProductTile(product = LeanProductTile.LeanProduct(token = productToken))
    }

    private fun productToken(): String = Token.generate<PRODUCT>().id
}
