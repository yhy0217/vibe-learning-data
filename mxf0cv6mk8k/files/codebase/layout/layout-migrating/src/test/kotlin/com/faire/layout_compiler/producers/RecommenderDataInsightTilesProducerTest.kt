package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_BRAND_INSIGHT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithInsightTiles
import com.faire.layout_compiler.WithTileRecoveryKeys
import com.faire.proto.data.InsightTile
import com.faire.retailers.insights.RetailerBrandInsightsFetcher
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RecommenderDataInsightTilesProducerTest {

    private val mockRetailerBrandInsightsFetcher = mockk<RetailerBrandInsightsFetcher>(relaxed = true)

    private val producer = RecommenderDataInsightTilesProducer(
        retailerBrandInsightsFetcher = mockRetailerBrandInsightsFetcher,
    )

    private val retailerToken = "r_retailer1".toToken<RETAILER>()

    private fun createMockContext(hasRetailer: Boolean = true): LayoutCompilerContext {
        val context = mockk<LayoutCompilerContext>(relaxed = true)
        if (hasRetailer) {
            every { context.retailerTokenOptional } returns retailerToken
            every { context.retailerToken } returns retailerToken
        } else {
            every { context.retailerTokenOptional } returns null
        }
        every { context.getEffectiveRecoveryKeys(any<WithTileRecoveryKeys<*>>()) } answers {
            firstArg<WithTileRecoveryKeys<*>>().recoveryKeys
        }
        return context
    }

    @Test
    fun `produces returns empty map when retailerTokenOptional is null`() {
        val context = createMockContext(hasRetailer = false)

        val result = producer.produces(
            context = context,
            adjustedRecommenderData = listOf(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `produces returns empty map when input is empty`() {
        val context = createMockContext()

        val result = producer.produces(
            context = context,
            adjustedRecommenderData = listOf(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `produces extracts insight tiles from single RecommenderDataWithInsightTiles`() {
        val context = createMockContext()
        val insightToken1 = "rbi_insight1".toToken<RETAILER_BRAND_INSIGHT>()
        val insightToken2 = "rbi_insight2".toToken<RETAILER_BRAND_INSIGHT>()

        val insightTile1 = InsightTile(insightToken = insightToken1.id)
        val insightTile2 = InsightTile(insightToken = insightToken2.id)

        val recommenderData = TestRecommenderDataWithInsightTiles(
            identifier = "test_insight_carousel",
            recommenderClassName = "TestInsightRecommender",
            onClickEventName = "click_insight",
            recoveryKeys = listOf(insightToken1, insightToken2),
            type = ComponentType.BUTTON,
        )

        every {
            mockRetailerBrandInsightsFetcher.getInsightTilesFromTokens(
                retailerToken,
                listOf(insightToken1, insightToken2),
                truncateBrandName = false,
            )
        } returns listOf(insightTile1, insightTile2)

        val result = producer.produces(
            context = context,
            adjustedRecommenderData = listOf(recommenderData),
        )

        assertThat(result).hasSize(2)
        assertThat(result.keys).containsExactlyInAnyOrder(insightToken1, insightToken2)
        assertThat(result[insightToken1]).isEqualTo(insightTile1)
        assertThat(result[insightToken2]).isEqualTo(insightTile2)
    }

    @Test
    fun `produces flattens insight tiles from multiple RecommenderDataWithInsightTiles`() {
        val context = createMockContext()
        val insightToken1 = "rbi_insight1".toToken<RETAILER_BRAND_INSIGHT>()
        val insightToken2 = "rbi_insight2".toToken<RETAILER_BRAND_INSIGHT>()
        val insightToken3 = "rbi_insight3".toToken<RETAILER_BRAND_INSIGHT>()

        val insightTile1 = InsightTile(insightToken = insightToken1.id)
        val insightTile2 = InsightTile(insightToken = insightToken2.id)
        val insightTile3 = InsightTile(insightToken = insightToken3.id)

        val recommenderData1 = TestRecommenderDataWithInsightTiles(
            identifier = "test_insight_carousel_1",
            recommenderClassName = "TestInsightRecommender1",
            onClickEventName = "click_insight_1",
            recoveryKeys = listOf(insightToken1, insightToken2),
            type = ComponentType.BUTTON,
        )

        val recommenderData2 = TestRecommenderDataWithInsightTiles(
            identifier = "test_insight_carousel_2",
            recommenderClassName = "TestInsightRecommender2",
            onClickEventName = "click_insight_2",
            recoveryKeys = listOf(insightToken3),
            type = ComponentType.BUTTON,
        )

        every {
            mockRetailerBrandInsightsFetcher.getInsightTilesFromTokens(
                retailerToken,
                listOf(insightToken1, insightToken2, insightToken3),
                truncateBrandName = false,
            )
        } returns listOf(insightTile1, insightTile2, insightTile3)

        val result = producer.produces(
            context = context,
            adjustedRecommenderData = listOf(recommenderData1, recommenderData2),
        )

        assertThat(result).hasSize(3)
        assertThat(result.keys).containsExactlyInAnyOrder(insightToken1, insightToken2, insightToken3)
    }

    @Test
    fun `produces filters out non-insight RecommenderData types`() {
        val context = createMockContext()
        val insightToken = "rbi_insight1".toToken<RETAILER_BRAND_INSIGHT>()

        val insightTile = InsightTile(insightToken = insightToken.id)

        val insightRecommenderData = TestRecommenderDataWithInsightTiles(
            identifier = "test_insight_carousel",
            recommenderClassName = "TestInsightRecommender",
            onClickEventName = "click_insight",
            recoveryKeys = listOf(insightToken),
            type = ComponentType.BUTTON,
        )

        val otherRecommenderData = TestRecommenderDataWithoutInsights(
            identifier = "test_other_carousel",
            recommenderClassName = "TestOtherRecommender",
            onClickEventName = "click_other",
            type = ComponentType.BUTTON,
        )

        every {
            mockRetailerBrandInsightsFetcher.getInsightTilesFromTokens(
                retailerToken,
                listOf(insightToken),
                truncateBrandName = false,
            )
        } returns listOf(insightTile)

        val result = producer.produces(
            context = context,
            adjustedRecommenderData = listOf(insightRecommenderData, otherRecommenderData),
        )

        assertThat(result).hasSize(1)
        assertThat(result.keys).containsExactly(insightToken)
    }

    @Test
    fun `produces handles empty recovery keys in RecommenderDataWithInsightTiles`() {
        val context = createMockContext()

        val recommenderData = TestRecommenderDataWithInsightTiles(
            identifier = "test_insight_carousel",
            recommenderClassName = "TestInsightRecommender",
            onClickEventName = "click_insight",
            recoveryKeys = listOf(),
            type = ComponentType.BUTTON,
        )

        val result = producer.produces(
            context = context,
            adjustedRecommenderData = listOf(recommenderData),
        )

        assertThat(result).isEmpty()
    }
}

private data class TestRecommenderDataWithInsightTiles(
    override val identifier: String?,
    override val recommenderClassName: String?,
    override val onClickEventName: String?,
    override var recoveryKeys: List<Token<RETAILER_BRAND_INSIGHT>>,
    override val type: ComponentType?,
) : RecommenderDataWithInsightTiles

private data class TestRecommenderDataWithoutInsights(
    override val identifier: String?,
    override val recommenderClassName: String?,
    override val onClickEventName: String?,
    override val type: ComponentType?,
) : RecommenderData
