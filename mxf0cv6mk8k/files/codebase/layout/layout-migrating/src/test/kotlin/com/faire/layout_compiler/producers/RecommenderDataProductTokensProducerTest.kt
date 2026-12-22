package com.faire.layout_compiler.producers

import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RecommenderDataProductTokensProducerTest {

    private val producer = RecommenderDataProductTokensProducer()
    private val context = UnimplementedLayoutCompilerContext()

    @Test
    fun `returns empty list when there are no product tiles`() {
        val updatedRecommenderData: List<RecommenderData> = listOf(
            SimpleRecommenderData(
                identifier = "id",
                onClickEventName = "event",
                recommenderClassName = "testClass",
                type = ComponentType.BUTTON,
            ),
        )

        val result = producer.produces(
            updatedRecommenderData = updatedRecommenderData,
            context = context,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `extracts product tokens from recommender data`() {
        val product1 = ProductForEnrichment(
            token = "p_product1".toToken(),
            impressionId = "impression_1",
        )
        val product2 = ProductForEnrichment(
            token = "p_product2".toToken(),
            impressionId = "impression_2",
        )

        val updatedRecommenderData: List<RecommenderData> = listOf(
            TestRecommenderDataWithProducts(
                recoveryKeys = listOf(
                    product1,
                    product2,
                ),
            ),
        )

        val result = producer.produces(
            updatedRecommenderData = updatedRecommenderData,
            context = context,
        )

        assertThat(result).containsExactly(
            "p_product1".toToken<PRODUCT>(),
            "p_product2".toToken<PRODUCT>(),
        )
    }

    private data class SimpleRecommenderData(
        override val identifier: String,
        override val onClickEventName: String?,
        override val recommenderClassName: String?,
        override val type: ComponentType?,
    ) : RecommenderData

    private data class TestRecommenderDataWithProducts(
        override var recoveryKeys: List<ProductForEnrichment>,
        override val identifier: String = "id",
        override val onClickEventName: String? = "event",
        override val recommenderClassName: String? = "testClass",
        override val type: ComponentType? = ComponentType.BUTTON,
        override val showVerticalImagery: Boolean? = null,
    ) : RecommenderDataWithProductTiles
}
