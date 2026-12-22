package com.faire.layout_compiler.producers

import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import com.faire.layout.BrandTileFactory
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutElementOrSduiComponent
import com.faire.layout.LeanProductTilesWithBrands
import com.faire.layout_compiler.ComponentRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LayoutElementEnricher
import com.faire.layout_compiler.LayoutElementRecommenderDataWithBrandTiles
import com.faire.layout_compiler.LayoutElementRecommenderDataWithProductTiles
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderSeed
import com.faire.layout_compiler.WithTileRecoveryKeys
import com.faire.layout_compiler.createTestRecommender
import com.faire.localization.StringTranslator
import com.faire.proto.data.BrandTile
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Type
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.RpcProduct
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RecommenderDataToComponentsProducerTest {

    private val mockStringTranslator = mockk<StringTranslator>(relaxed = true)
    private val mockBrandTileFactory = mockk<BrandTileFactory>(relaxed = true)
    private val mockImpressionsRecorder = mockk<ImpressionsRecorder>(relaxed = true)
    private val mockGenericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>(relaxed = true)
    private val mockContext = mockk<LayoutCompilerContext>(relaxed = true) {
        every { getEffectiveRecoveryKeys(any<WithTileRecoveryKeys<*>>()) } answers {
            firstArg<WithTileRecoveryKeys<*>>().recoveryKeys
        }
    }

    // Captures the enriched layout element passed to the SDUI converter
    private var capturedLayoutElement: LayoutElement? = null

    // Real enricher with mock dependencies
    private val enricher = LayoutElementEnricher(
        stringTranslator = mockStringTranslator,
        brandTileFactory = mockBrandTileFactory,
        impressionsRecorder = mockImpressionsRecorder,
    )

    private val producer = RecommenderDataToComponentsProducer(
        recommenderComponentsConverter = RecommenderComponentsConverter(
            genericServerDrivenLayoutConverter = mockGenericServerDrivenLayoutConverter,
            enricher = enricher,
        ),
    )

    // Test recommender with enricher injected
    private val testRecommender = createTestRecommender(mockGenericServerDrivenLayoutConverter, enricher)

    @BeforeEach
    fun setup() {
        capturedLayoutElement = null

        every { mockContext.recommenderByClassName } returns mapOf(
            "TestRecommender" to testRecommender,
        )

        // Capture the enriched layout element when convertToSduiComponents is called
        every {
            mockGenericServerDrivenLayoutConverter.convertToSduiComponents(any(), any(), any(), any())
        } answers {
            val layoutElementOrSduiComponents = firstArg<List<LayoutElementOrSduiComponent>>()
            capturedLayoutElement = layoutElementOrSduiComponents.firstOrNull()?.layoutElement
            listOf(Component())
        }
    }

    // ==================== PRODUCT TILE TESTS ====================

    @Nested
    inner class LeanProductTileEnrichment {

        @Test
        fun `enriches LARGE_PRODUCT_GRID with lean product tiles using impression id`() {
            val productToken = "p_product1"
            val impressionId = "impression_1"
            val brandToken = "b_brand1"

            val rpcProduct = RpcProduct(token = productToken, productCandidateId = impressionId)
            val leanProductTile = createLeanProductTile(productToken, brandToken, impressionId)

            val layoutElement = LayoutElement(
                type = Type.LARGE_PRODUCT_GRID,
                tokens = listOf(productToken),
                rpcProducts = listOf(rpcProduct),
                recommenderClassName = "TestRecommender",
            )

            val recommenderData = LayoutElementRecommenderDataWithProductTiles(
                layoutElement = layoutElement,
                layoutElementIdentifier = "test_carousel",
                layoutElementRecommenderClassName = "TestRecommender",
            )

            producer.produces(
                context = mockContext,
                adjustedRecommenderData = listOf(recommenderData),
                leanProductTilesByImpressionIdByRecommenderData = mapOf(recommenderData to mapOf(impressionId to leanProductTile)),
                recommenderDataLeanProductTilesWithBrands = LeanProductTilesWithBrands(products = mapOf(), brands = mapOf()),
                recommenderDataQuickAddProductTilesByToken = mapOf(),
                recommenderDataBrandTilesByRecommender = mapOf(),
                recommenderDataLayoutBrandsByToken = mapOf(),
                recommenderDataBrandReviewSummaries = mapOf(),
                recommenderDataFlashSaleTilesByToken = mapOf(),
                recommenderDataInsightTilesByToken = mapOf(),
                recommenderDataCategoryTilesMap = mapOf(),
                recommenderDataImageFanTilesMap = mapOf(),
            )

            assertThat(capturedLayoutElement!!.layoutElementData).hasSize(1)
            assertThat(capturedLayoutElement!!.layoutElementData[0].leanProductTile).isEqualTo(leanProductTile)
        }
    }

    // ==================== BRAND TILE TESTS ====================

    @Nested
    inner class DefaultBrandTileEnrichment {

        @Test
        fun `enriches default brand tiles with impression IDs`() {
            val brandToken = "b_brand1".toToken<TokenType.BRAND>()
            val brandTile = BrandTile(token = brandToken.id, name = "Test Brand")
            val brandTileWithImpressionId = brandTile.copy(impressionId = "imp_123")

            val layoutElement = LayoutElement(
                type = Type.SMALL_MAKER_TILE_CAROUSEL,
                tokens = listOf(brandToken.id),
                recommenderClassName = "TestRecommender",
            )

            val recommenderData = LayoutElementRecommenderDataWithBrandTiles(
                layoutElement = layoutElement,
                layoutElementIdentifier = "test_carousel",
                layoutElementRecommenderClassName = "TestRecommender",
            )

            every { mockImpressionsRecorder.populateImpressionIdsForBrandTiles(any()) } returns listOf(brandTileWithImpressionId)

            producer.produces(
                context = mockContext,
                adjustedRecommenderData = listOf(recommenderData),
                leanProductTilesByImpressionIdByRecommenderData = mapOf(),
                recommenderDataLeanProductTilesWithBrands = LeanProductTilesWithBrands(products = mapOf(), brands = mapOf()),
                recommenderDataQuickAddProductTilesByToken = mapOf(),
                recommenderDataBrandTilesByRecommender = mapOf(recommenderData to mapOf(brandToken to brandTile)),
                recommenderDataLayoutBrandsByToken = mapOf(),
                recommenderDataBrandReviewSummaries = mapOf(),
                recommenderDataFlashSaleTilesByToken = mapOf(),
                recommenderDataInsightTilesByToken = mapOf(),
                recommenderDataCategoryTilesMap = mapOf(),
                recommenderDataImageFanTilesMap = mapOf(),
            )

            assertThat(capturedLayoutElement!!.layoutElementData).hasSize(1)
            assertThat(capturedLayoutElement!!.layoutElementData[0].brandTile).isEqualTo(brandTileWithImpressionId)
        }
    }

    // ==================== RECOMMENDER RESOLUTION TESTS ====================

    @Nested
    inner class RecommenderResolution {

        @Test
        fun `uses LayoutElement fallback when recommender is not found for LayoutElementRecommender components`() {
            val layoutElement = LayoutElement(
                type = Type.LARGE_PRODUCT_GRID,
                tokens = listOf("p_product1"),
                rpcProducts = listOf(RpcProduct(token = "p_product1", productCandidateId = "imp_1")),
                recommenderClassName = "NonExistentRecommender",
            )

            val recommenderData = LayoutElementRecommenderDataWithProductTiles(
                layoutElement = layoutElement,
                layoutElementIdentifier = "test_carousel",
                layoutElementRecommenderClassName = "NonExistentRecommender",
            )

            val result = producer.produces(
                context = mockContext,
                adjustedRecommenderData = listOf(recommenderData),
                leanProductTilesByImpressionIdByRecommenderData = mapOf(),
                recommenderDataLeanProductTilesWithBrands = LeanProductTilesWithBrands(products = mapOf(), brands = mapOf()),
                recommenderDataQuickAddProductTilesByToken = mapOf(),
                recommenderDataBrandTilesByRecommender = mapOf(),
                recommenderDataLayoutBrandsByToken = mapOf(),
                recommenderDataBrandReviewSummaries = mapOf(),
                recommenderDataFlashSaleTilesByToken = mapOf(),
                recommenderDataInsightTilesByToken = mapOf(),
                recommenderDataCategoryTilesMap = mapOf(),
                recommenderDataImageFanTilesMap = mapOf(),
            )

            // LayoutElementRecommenderDataInterface uses convertLayoutElementFallback when recommender not found
            assertThat(result.orderedComponents).hasSize(1)
        }
    }

    @Test
    fun `a recommender throwing in convert is isolated and does not drop sibling components`() {
        val goodComponent = Component(id = "good_component")
        val goodRecommender = mockk<ComponentRecommender<RecommenderData, RecommenderData>>(relaxed = true)
        every { goodRecommender.convert(any(), any(), any()) } returns listOf(goodComponent)
        val badRecommender = mockk<ComponentRecommender<RecommenderData, RecommenderData>>(relaxed = true)
        every { badRecommender.convert(any(), any(), any()) } throws RuntimeException("boom")
        every { badRecommender.getRecommenderProductArea() } returns ProductArea.RETAILER_LAYOUT_ELEMENTS

        every { mockContext.recommenderByClassName } returns mapOf(
            "GoodRecommender" to goodRecommender,
            "BadRecommender" to badRecommender,
        )

        val result = producer.produces(
            context = mockContext,
            adjustedRecommenderData = listOf(
                RecommenderSeed(recommenderClassName = "BadRecommender"),
                RecommenderSeed(recommenderClassName = "GoodRecommender"),
            ),
            leanProductTilesByImpressionIdByRecommenderData = mapOf(),
            recommenderDataLeanProductTilesWithBrands = LeanProductTilesWithBrands(products = mapOf(), brands = mapOf()),
            recommenderDataQuickAddProductTilesByToken = mapOf(),
            recommenderDataBrandTilesByRecommender = mapOf(),
            recommenderDataLayoutBrandsByToken = mapOf(),
            recommenderDataBrandReviewSummaries = mapOf(),
            recommenderDataFlashSaleTilesByToken = mapOf(),
            recommenderDataInsightTilesByToken = mapOf(),
            recommenderDataCategoryTilesMap = mapOf(),
            recommenderDataImageFanTilesMap = mapOf(),
        )

        // The failing recommender contributes nothing; the surviving recommender still renders.
        assertThat(result.orderedComponents).containsExactly(goodComponent)
    }

    // ==================== HELPER FUNCTIONS ====================

    private fun createLeanProductTile(
        productToken: String,
        brandToken: String,
        impressionId: String,
    ): LeanProductTile {
        return LeanProductTile(
            product = LeanProductTile.LeanProduct(
                token = productToken,
                brandToken = brandToken,
                impressionId = impressionId,
            ),
        )
    }
}
