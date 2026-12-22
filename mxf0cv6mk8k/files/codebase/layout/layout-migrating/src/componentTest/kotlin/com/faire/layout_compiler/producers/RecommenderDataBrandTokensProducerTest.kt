package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.BrandForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithBrandTiles
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RecommenderDataBrandTokensProducerTest {

    private val producer = RecommenderDataBrandTokensProducer()
    private val context = UnimplementedLayoutCompilerContext()

    @Test
    fun `produces brand tokens from brand-based recommenders`() {
        val brand1 = Token.valueOf<BRAND>("b_brand1")
        val brand2 = Token.valueOf<BRAND>("b_brand2")

        val data = listOf<RecommenderData>(
            TestBrandTilesData(
                listOf(BrandForEnrichment(token = brand1), BrandForEnrichment(token = brand2)),
                identifier = "test_brand_tiles_recommender",
            ),
            TestOtherRecommenderData,
        )

        val result = producer.produces(data, context)

        assertThat(result).containsExactlyInAnyOrder(brand1, brand2)
    }

    @Test
    fun `filters out non brand recommender and produces brand recommender`() {
        val brand1 = Token.valueOf<BRAND>("b_brand1")
        val brand2 = Token.valueOf<BRAND>("b_brand2")

        val data = listOf<RecommenderData>(
            TestOtherRecommenderData,
            TestBrandTilesData(
                listOf(BrandForEnrichment(token = brand1), BrandForEnrichment(token = brand2)),
                identifier = "test_brand_tiles_recommender",
            ),
        )

        val result = producer.produces(data, context)

        assertThat(result).containsExactlyInAnyOrder(brand1, brand2)
    }

    @Test
    fun `produces empty set when there are no brand-based recommenders`() {
        val data = listOf<RecommenderData>(
            TestOtherRecommenderData,
        )

        val result = producer.produces(data, context)

        assertThat(result).isEmpty()
    }

    private data class TestBrandTilesData(
        override var recoveryKeys: List<BrandForEnrichment>,
        override val identifier: String,
    ) : RecommenderDataWithBrandTiles {
        override val onClickEventName: String? = null
        override val recommenderClassName: String? = null
        override val type: ComponentType = ComponentType.BUTTON
    }

    private object TestOtherRecommenderData : RecommenderData {
        override val identifier: String
            get() = "test_other_recommender"
        override val onClickEventName: String? = null
        override val recommenderClassName: String? = null
        override val type: ComponentType = ComponentType.BUTTON
    }
}
