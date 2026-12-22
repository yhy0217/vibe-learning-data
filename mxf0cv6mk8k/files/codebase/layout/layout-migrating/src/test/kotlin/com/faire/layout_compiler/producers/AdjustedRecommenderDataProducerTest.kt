package com.faire.layout_compiler.producers

import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.ComponentRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutElementRecommenderDataWithProductTiles
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.toLayoutElementRecommenderData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.RpcProduct
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class AdjustedRecommenderDataProducerTest {

    private val mockImpressionsRecorder = mockk<ImpressionsRecorder>(relaxed = true)

    private val producer = AdjustedRecommenderDataProducer(
        impressionsRecorder = mockImpressionsRecorder,
    )

    private lateinit var testContext: UnimplementedLayoutCompilerContext

    @BeforeEach
    fun setUp() {
        testContext = UnimplementedLayoutCompilerContext()
    }

    @Test
    fun `a recommender throwing during finalAdjustment is isolated and does not drop sibling data`() {
        val goodData = LayoutElement(recommenderClassName = "GoodRecommender", tokens = listOf("p_1"))
            .toLayoutElementRecommenderData()
        val badData = LayoutElement(recommenderClassName = "BadRecommender", tokens = listOf("p_2"))
            .toLayoutElementRecommenderData()

        val goodRecommender = mockk<ComponentRecommender<RecommenderData, RecommenderData>>(relaxed = true)
        every { goodRecommender.finalAdjustment(any(), any(), any()) } returns goodData
        val badRecommender = mockk<ComponentRecommender<RecommenderData, RecommenderData>>(relaxed = true)
        every { badRecommender.finalAdjustment(any(), any(), any()) } throws RuntimeException("boom")
        every { badRecommender.getRecommenderProductArea() } returns ProductArea.RETAILER_LAYOUT_ELEMENTS

        mockkObject(testContext) {
            every { testContext.recommenderByClassName } returns mapOf(
                "GoodRecommender" to goodRecommender,
                "BadRecommender" to badRecommender,
            )

            val result = producer.produces(
                filteredRecommenderData = listOf(badData, goodData),
                context = testContext,
            )

            assertThat(result).hasSize(1)
            assertThat(result.single().recommenderClassName).isEqualTo("GoodRecommender")
        }
    }

    @Nested
    inner class EnsureImpressionIds {

        @Test
        fun `returns non-product recommender data unchanged`() {
            val recommenderData = SimpleRecommenderData(
                identifier = "id",
                onClickEventName = "event",
                recommenderClassName = "testClass",
                type = ComponentType.BUTTON,
            )

            val result = producer.produces(
                filteredRecommenderData = listOf(recommenderData),
                context = testContext,
            )

            assertThat(result).hasSize(1)
            assertThat(result[0]).isEqualTo(recommenderData)
        }

        @Test
        fun `generates impressionId for products missing it`() {
            every { mockImpressionsRecorder.generateImpressionId() } returns "generated_impression"

            val product = ProductForEnrichment(token = "p_product1".toToken(), impressionId = null)
            val recommenderData = TestRecommenderDataWithProducts(
                recoveryKeys = listOf(product),
            )

            val result = producer.produces(
                filteredRecommenderData = listOf(recommenderData),
                context = testContext,
            )

            assertThat(result).hasSize(1)
            val resultData = result[0] as RecommenderDataWithProductTiles
            val effectiveKeys = testContext.getEffectiveRecoveryKeys(resultData)
            assertThat(effectiveKeys).hasSize(1)
            assertThat(effectiveKeys[0].impressionId).isEqualTo("generated_impression")
        }

        @Test
        fun `preserves existing impressionId`() {
            val product = ProductForEnrichment(token = "p_product1".toToken(), impressionId = "existing_impression")
            val recommenderData = TestRecommenderDataWithProducts(
                recoveryKeys = listOf(product),
            )

            val result = producer.produces(
                filteredRecommenderData = listOf(recommenderData),
                context = testContext,
            )

            assertThat(result).hasSize(1)
            val resultData = result[0] as RecommenderDataWithProductTiles
            val effectiveKeys = testContext.getEffectiveRecoveryKeys(resultData)
            assertThat(effectiveKeys).hasSize(1)
            assertThat(effectiveKeys[0].impressionId).isEqualTo("existing_impression")
        }

        @Test
        fun `generates unique impressionIds for multiple products`() {
            every { mockImpressionsRecorder.generateImpressionId() } returnsMany listOf(
                "impression_1",
                "impression_2",
                "impression_3",
            )

            val recommenderData = TestRecommenderDataWithProducts(
                recoveryKeys = listOf(
                    ProductForEnrichment(token = "p_product1".toToken(), impressionId = null),
                    ProductForEnrichment(token = "p_product2".toToken(), impressionId = null),
                    ProductForEnrichment(token = "p_product3".toToken(), impressionId = null),
                ),
            )

            val result = producer.produces(
                filteredRecommenderData = listOf(recommenderData),
                context = testContext,
            )

            assertThat(result).hasSize(1)
            val resultData = result[0] as RecommenderDataWithProductTiles
            val effectiveKeys = testContext.getEffectiveRecoveryKeys(resultData)
            assertThat(effectiveKeys).hasSize(3)
            assertThat(effectiveKeys[0].impressionId).isEqualTo("impression_1")
            assertThat(effectiveKeys[1].impressionId).isEqualTo("impression_2")
            assertThat(effectiveKeys[2].impressionId).isEqualTo("impression_3")
        }

        @Test
        fun `handles mix of existing and missing impressionIds`() {
            every { mockImpressionsRecorder.generateImpressionId() } returns "generated_impression"

            val recommenderData = TestRecommenderDataWithProducts(
                recoveryKeys = listOf(
                    ProductForEnrichment(token = "p_product1".toToken(), impressionId = "existing_1"),
                    ProductForEnrichment(token = "p_product2".toToken(), impressionId = null),
                    ProductForEnrichment(token = "p_product3".toToken(), impressionId = "existing_3"),
                ),
            )

            val result = producer.produces(
                filteredRecommenderData = listOf(recommenderData),
                context = testContext,
            )

            assertThat(result).hasSize(1)
            val resultData = result[0] as RecommenderDataWithProductTiles
            val effectiveKeys = testContext.getEffectiveRecoveryKeys(resultData)
            assertThat(effectiveKeys).hasSize(3)
            assertThat(effectiveKeys[0].impressionId).isEqualTo("existing_1")
            assertThat(effectiveKeys[1].impressionId).isEqualTo("generated_impression")
            assertThat(effectiveKeys[2].impressionId).isEqualTo("existing_3")
        }

        @Test
        fun `handles empty impressionId string as missing`() {
            every { mockImpressionsRecorder.generateImpressionId() } returns "generated_impression"

            val product = ProductForEnrichment(token = "p_product1".toToken(), impressionId = "")
            val recommenderData = TestRecommenderDataWithProducts(
                recoveryKeys = listOf(product),
            )

            val result = producer.produces(
                filteredRecommenderData = listOf(recommenderData),
                context = testContext,
            )

            assertThat(result).hasSize(1)
            val resultData = result[0] as RecommenderDataWithProductTiles
            val effectiveKeys = testContext.getEffectiveRecoveryKeys(resultData)
            assertThat(effectiveKeys).hasSize(1)
            assertThat(effectiveKeys[0].impressionId).isEqualTo("generated_impression")
        }
    }

    @Nested
    inner class LayoutElementRecommenderDataSync {

        @Test
        fun `syncs rpcProducts field on LayoutElement-based recommender data`() {
            every { mockImpressionsRecorder.generateImpressionId() } returns "generated_impression"

            val layoutElement = LayoutElement(
                type = LayoutElement.Type.PRODUCT_TILE_CAROUSEL,
                tokens = listOf("p_product1", "p_product2"),
                rpcProducts = listOf(
                    RpcProduct(token = "p_product1", productCandidateId = null),
                    RpcProduct(token = "p_product2", productCandidateId = null),
                ),
                identifier = "test_id",
                recommenderClassName = "TestRecommender",
            )
            val recommenderData = layoutElement.toLayoutElementRecommenderData()

            val result = producer.produces(
                filteredRecommenderData = listOf(recommenderData),
                context = testContext,
            )

            assertThat(result).hasSize(1)
            val resultData = result[0] as LayoutElementRecommenderDataWithProductTiles

            // The layoutElement.rpcProducts should be updated with productCandidateIds
            assertThat(resultData.layoutElement.rpcProducts).hasSize(2)
            assertThat(resultData.layoutElement.rpcProducts[0].productCandidateId).isEqualTo("generated_impression")
            assertThat(resultData.layoutElement.rpcProducts[1].productCandidateId).isEqualTo("generated_impression")
        }

        @Test
        fun `preserves other LayoutElement fields when syncing rpcProducts`() {
            every { mockImpressionsRecorder.generateImpressionId() } returns "generated_impression"

            val layoutElement = LayoutElement(
                type = LayoutElement.Type.PRODUCT_TILE_CAROUSEL,
                tokens = listOf("p_product1"),
                rpcProducts = listOf(
                    RpcProduct(token = "p_product1", productCandidateId = null),
                ),
                identifier = "test_id",
                recommenderClassName = "TestRecommender",
                mainText = "Main Text",
                descriptionText = "Description",
                onClickEventName = "test_event",
            )
            val recommenderData = layoutElement.toLayoutElementRecommenderData()

            val result = producer.produces(
                filteredRecommenderData = listOf(recommenderData),
                context = testContext,
            )

            assertThat(result).hasSize(1)
            val resultData = result[0] as LayoutElementRecommenderDataWithProductTiles

            // Other fields should be preserved
            assertThat(resultData.layoutElement.mainText).isEqualTo("Main Text")
            assertThat(resultData.layoutElement.descriptionText).isEqualTo("Description")
            assertThat(resultData.layoutElement.onClickEventName).isEqualTo("test_event")
            assertThat(resultData.layoutElement.identifier).isEqualTo("test_id")
        }
    }

    @Nested
    inner class ModifiedRecoveryKeysTracking {

        @Test
        fun `stores modified recovery keys in context`() {
            every { mockImpressionsRecorder.generateImpressionId() } returns "generated_impression"

            val product = ProductForEnrichment(token = "p_product1".toToken(), impressionId = null)
            val recommenderData = TestRecommenderDataWithProducts(
                recoveryKeys = listOf(product),
            )

            val result = producer.produces(
                filteredRecommenderData = listOf(recommenderData),
                context = testContext,
            )

            assertThat(result).hasSize(1)
            val resultData = result[0] as RecommenderDataWithProductTiles

            // The context should return the modified keys via getEffectiveRecoveryKeys
            val effectiveKeys = testContext.getEffectiveRecoveryKeys(resultData)
            assertThat(effectiveKeys).hasSize(1)
            assertThat(effectiveKeys[0].token).isEqualTo("p_product1".toToken<PRODUCT>())
            assertThat(effectiveKeys[0].impressionId).isEqualTo("generated_impression")
        }

        @Test
        fun `effective recovery keys differ from original when modified`() {
            every { mockImpressionsRecorder.generateImpressionId() } returns "generated_impression"

            val originalProduct = ProductForEnrichment(token = "p_product1".toToken(), impressionId = null)
            val recommenderData = TestRecommenderDataWithProducts(
                recoveryKeys = listOf(originalProduct),
            )

            val result = producer.produces(
                filteredRecommenderData = listOf(recommenderData),
                context = testContext,
            )

            val resultData = result[0] as RecommenderDataWithProductTiles

            // Original data still has null impressionId
            assertThat(recommenderData.recoveryKeys[0].impressionId).isNull()

            // But effective keys have the generated one
            val effectiveKeys = testContext.getEffectiveRecoveryKeys(resultData)
            assertThat(effectiveKeys[0].impressionId).isEqualTo("generated_impression")
        }
    }

    private data class SimpleRecommenderData(
        override val identifier: String,
        override val onClickEventName: String?,
        override val recommenderClassName: String?,
        override val type: ComponentType?,
    ) : RecommenderData

    private data class TestRecommenderDataWithProducts(
        override val recoveryKeys: List<ProductForEnrichment>,
        override val identifier: String = "id",
        override val onClickEventName: String? = "event",
        override val recommenderClassName: String? = "testClass",
        override val type: ComponentType? = ComponentType.BUTTON,
        override val showVerticalImagery: Boolean? = null,
    ) : RecommenderDataWithProductTiles
}
