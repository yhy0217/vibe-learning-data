package com.faire.layout_compiler

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.toProductTileData
import com.faire.proto.data.RankingCandidateDebugInfo
import com.faire.proto.data.RankingCandidateDebugStepInfo
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.proto.data.RetrievalAndRankingDebugInfoPerProduct
import com.faire.proto.data.RetrievalDebugInfo
import com.faire.proto.data.RetrievalSourceInfo
import com.faire.proto.data.RetrievalSourcesInfoPerProduct
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val FIRST_RETRIEVAL_SOURCES = RetrievalSourcesInfoPerProduct(
    selectedSource = RetrievalSourceInfo(namedQuery = "PRIMARY_RELEVANCE_QUERY", rank = 1),
)
private val SECOND_RETRIEVAL_SOURCES = RetrievalSourcesInfoPerProduct(
    selectedSource = RetrievalSourceInfo(namedQuery = "SKU_RELEVANCE_QUERY", rank = 2),
)
private val FIRST_RANKING = RankingCandidateDebugInfo(
    steps = listOf(RankingCandidateDebugStepInfo(name = "MODEL", positionAfterStep = 0, scoreAfterStep = 0.9)),
)
private val SECOND_RANKING = RankingCandidateDebugInfo(
    steps = listOf(RankingCandidateDebugStepInfo(name = "MODEL", positionAfterStep = 1, scoreAfterStep = 0.4)),
)

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RecommenderDataWithRetrievalAndRankingDebugInfoTest {
    private val context = UnimplementedLayoutCompilerContext()

    private val firstKey = ProductForEnrichment(token = "p_one".toToken(), impressionId = "c1")
    private val secondKey = ProductForEnrichment(token = "p_two".toToken(), impressionId = "c2")

    @Test
    fun `indexes debug rows by impression id in recovery-key order`() {
        val debugInfo = RetrievalAndRankingDebugInfo(
            retrievalDebugInfo = RetrievalDebugInfo(
                orderedSourcesInfo = listOf(FIRST_RETRIEVAL_SOURCES, SECOND_RETRIEVAL_SOURCES),
            ),
            rankingDebugInfoForProducts = listOf(FIRST_RANKING, SECOND_RANKING),
        )

        val indexed = RecommenderDataWithRetrievalAndRankingDebugInfo.indexByImpressionId(
            recoveryKeys = listOf(firstKey, secondKey),
            retrievalAndRankingDebugInfo = debugInfo,
        )

        assertThat(indexed).isEqualTo(
            mapOf(
                "c1" to RetrievalAndRankingDebugInfoPerProduct(
                    retrievalDebugInfo = FIRST_RETRIEVAL_SOURCES,
                    rankingDebugInfo = FIRST_RANKING,
                ),
                "c2" to RetrievalAndRankingDebugInfoPerProduct(
                    retrievalDebugInfo = SECOND_RETRIEVAL_SOURCES,
                    rankingDebugInfo = SECOND_RANKING,
                ),
            ),
        )
    }

    @Test
    fun `indexes nothing when search returned no debug info`() {
        val indexed = RecommenderDataWithRetrievalAndRankingDebugInfo.indexByImpressionId(
            recoveryKeys = listOf(firstKey, secondKey),
            retrievalAndRankingDebugInfo = null,
        )

        assertThat(indexed).isEmpty()
    }

    @Test
    fun `recovered tiles carry debug info matched by impression id`() {
        val secondDebugInfo = RetrievalAndRankingDebugInfoPerProduct(
            retrievalDebugInfo = SECOND_RETRIEVAL_SOURCES,
            rankingDebugInfo = SECOND_RANKING,
        )
        val data = DebugInfoData(
            recoveryKeys = listOf(firstKey, secondKey),
            retrievalAndRankingDebugInfoByImpressionId = mapOf("c2" to secondDebugInfo),
        )
        val batch = TileBatch.buildFromProductTileData(
            productTileDataByImpressionId = mapOf("c2" to tile("p_two"), "c1" to tile("p_one")),
            leanProductTileBrands = mapOf(),
            quickAddProductTilesByToken = mapOf(),
            brandTilesByToken = mapOf(),
            layoutBrandsByToken = mapOf(),
            brandReviewSummaries = mapOf(),
            insightTilesByToken = mapOf(),
            flashSaleTilesByToken = mapOf(),
            categoryTilesMap = mapOf(),
            imageFanTilesMap = mapOf(),
        )

        val tiles = data.recoverOrderedProductTiles(context, batch)

        assertThat(tiles.map { it.productTile.product?.token to it.productTile.retrievalAndRankingDebugInfo })
            .containsExactly(
                "p_one" to null,
                "p_two" to secondDebugInfo.toProductTileData(),
            )
    }

    private fun tile(token: String): ProductTileData = ProductTileData(product = ProductTileData.Product(token = token))

    private data class DebugInfoData(
        override val recoveryKeys: List<ProductForEnrichment>,
        override val retrievalAndRankingDebugInfoByImpressionId: Map<String, RetrievalAndRankingDebugInfoPerProduct>,
        override val recommenderClassName: String? = "DebugInfo",
    ) : RecommenderDataWithRetrievalAndRankingDebugInfo {
        override val identifier: String? = null
        override val onClickEventName: String? = null
        override val type: ComponentType? = ComponentType.PRODUCT_TILE_GRID
        override val showVerticalImagery: Boolean? = null
    }
}
