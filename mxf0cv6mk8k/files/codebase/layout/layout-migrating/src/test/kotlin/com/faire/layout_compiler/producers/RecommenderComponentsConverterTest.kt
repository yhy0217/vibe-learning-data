package com.faire.layout_compiler.producers

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductForEnrichment
import com.faire.layout_compiler.ComponentRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.WithTileRecoveryKeys
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test

private const val RECOMMENDER_CLASS_NAME = "ProductRecommender"
private const val CANDIDATE_SET_ID = "candidate_set"
private const val CACHED_REQUEST_ID = "cached_request"

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RecommenderComponentsConverterTest {
    private val context = mockk<LayoutCompilerContext>(relaxed = true) {
        every { getEffectiveRecoveryKeys(any<WithTileRecoveryKeys<*>>()) } answers {
            firstArg<WithTileRecoveryKeys<*>>().recoveryKeys
        }
        every { recommenderByClassName } returns mapOf(
            RECOMMENDER_CLASS_NAME to mockk<ComponentRecommender<RecommenderData, RecommenderData>>(relaxed = true),
        )
    }

    private val converter = RecommenderComponentsConverter(
        genericServerDrivenLayoutConverter = mockk(relaxed = true),
        enricher = mockk(relaxed = true),
    )

    @Test
    fun `collects candidate set and cached request ids by impression id from recommender products`() {
        val data = ProductRecommenderData(
            recoveryKeys = listOf(
                ProductForEnrichment(
                    token = "p_tagged".toToken(),
                    impressionId = "impression_tagged",
                    postSlottingCandidateSetId = CANDIDATE_SET_ID,
                    cachedRequestId = CACHED_REQUEST_ID,
                ),
                ProductForEnrichment(token = "p_untagged".toToken(), impressionId = "impression_untagged"),
                ProductForEnrichment(
                    token = "p_no_impression".toToken(),
                    postSlottingCandidateSetId = CANDIDATE_SET_ID,
                    cachedRequestId = CACHED_REQUEST_ID,
                ),
            ),
        )

        val result = converter.convert(context, listOf(data to TileBatch.EMPTY))

        assertThat(result.postSlottingCandidateSetIdByImpressionId)
            .containsOnly(entry("impression_tagged", CANDIDATE_SET_ID))
        assertThat(result.cachedRequestIdByImpressionId)
            .containsOnly(entry("impression_tagged", CACHED_REQUEST_ID))
    }

    private data class ProductRecommenderData(
        override val recoveryKeys: List<ProductForEnrichment>,
        override val recommenderClassName: String? = RECOMMENDER_CLASS_NAME,
    ) : RecommenderDataWithProductTiles {
        override val identifier: String? = null
        override val onClickEventName: String? = null
        override val type: ComponentType? = null
        override val showVerticalImagery: Boolean? = null
    }
}
