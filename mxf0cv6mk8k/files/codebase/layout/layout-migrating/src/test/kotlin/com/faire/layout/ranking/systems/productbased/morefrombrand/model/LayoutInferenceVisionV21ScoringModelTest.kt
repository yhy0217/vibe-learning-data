package com.faire.layout.ranking.systems.productbased.morefrombrand.model

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.grpc.TestGrpcCall
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ranking.systems.productbased.morefrombrand.MoreFromBrandRankingContext
import com.faire.layout.ranking.systems.productbased.morefrombrand.features.MoreFromBrandFeaturesContext
import com.faire.proto.data.Product
import com.faire.proto.inference.pipeline.services.InferencePipelineServiceClient
import com.faire.proto.inference.pipeline.types.FeatureValue
import com.faire.proto.inference.pipeline.types.Features
import com.faire.proto.inference.pipeline.types.InferencePipelineResponse
import com.faire.ranking.RankingProduct
import com.faire.search.ranking.model.candidatescore.CandidateScore
import com.faire.search.scores.DownrankScore
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH_QUERY_UNDERSTANDING_AND_RETRIEVAL)
internal class LayoutInferenceVisionV21ScoringModelTest {
    private val mockInferencePipelineServiceClient = mockk<InferencePipelineServiceClient>()

    @Test
    fun `scoreCandidates returns VisionV2_1 similarity scores`() {
        val product1 = createRankingProduct("p_product1")
        val product2 = createRankingProduct("p_product2")
        val candidates = listOf(product1, product2)

        every {
            mockInferencePipelineServiceClient.ProductProductVisionV21Scorer()
        } returns TestGrpcCall.makeGrpcCall { request ->
            InferencePipelineResponse(
                itemFeatures = request.itemFeatures.map { features ->
                    val productToken = features.features["product_token"]?.stringValue
                    val similarityScore = when (productToken) {
                        product1.token.id -> 0.8
                        product2.token.id -> 0.6
                        else -> 0.0
                    }
                    Features(
                        features = mapOf(
                            "product_token" to FeatureValue(stringValue = productToken),
                            "last_nux_product_current_product_candidate_product_vision_v2_1_cosine_similarity" to
                                FeatureValue(doubleValue = similarityScore),
                        ),
                    )
                },
            )
        }

        val anchorProduct = createRankingProduct("p_anchor")
        val context = createMockContext(anchorProduct)
        val factory = LayoutInferenceVisionV21ScoringModel.Factory(
            inferencePipelineServiceClient = mockInferencePipelineServiceClient,
        )
        val scorer = factory.create(context)!!

        val scores = scorer.batchScoreCandidates(candidates)

        assertThat(scores).hasSize(2)
        assertThat(scores[0].getName()).isEqualTo(LayoutInferenceVisionV21ScoringModel.VISION_V21_SCORER_NAME)
        assertThat(scores[0].getTypedScore()).isEqualTo(CandidateScore.Score.Known(0.8))
        assertThat(scores[1].getTypedScore()).isEqualTo(CandidateScore.Score.Known(0.6))
    }

    @Test
    fun `scoreCandidates returns 0 when response item is missing`() {
        val product1 = createRankingProduct("p_product1")
        val candidates = listOf(product1)

        every {
            mockInferencePipelineServiceClient.ProductProductVisionV21Scorer()
        } returns TestGrpcCall.makeGrpcCall { _ ->
            InferencePipelineResponse(
                itemFeatures = listOf(),
            )
        }

        val anchorProduct = createRankingProduct("p_anchor")
        val context = createMockContext(anchorProduct)
        val factory = LayoutInferenceVisionV21ScoringModel.Factory(
            inferencePipelineServiceClient = mockInferencePipelineServiceClient,
        )
        val scorer = factory.create(context)!!

        val scores = scorer.batchScoreCandidates(candidates)

        assertThat(scores).hasSize(1)
        assertThat(scores[0].getTypedScore()).isEqualTo(CandidateScore.Score.Known(0.0))
    }

    @Test
    fun `scoreCandidates returns 0 when similarity score is null`() {
        val product1 = createRankingProduct("p_product1")
        val candidates = listOf(product1)

        every {
            mockInferencePipelineServiceClient.ProductProductVisionV21Scorer()
        } returns TestGrpcCall.makeGrpcCall { request ->
            InferencePipelineResponse(
                itemFeatures = request.itemFeatures.map { features ->
                    val productToken = features.features["product_token"]?.stringValue
                    Features(
                        features = mapOf(
                            "product_token" to FeatureValue(stringValue = productToken),
                        ),
                    )
                },
            )
        }

        val anchorProduct = createRankingProduct("p_anchor")
        val context = createMockContext(anchorProduct)
        val factory = LayoutInferenceVisionV21ScoringModel.Factory(
            inferencePipelineServiceClient = mockInferencePipelineServiceClient,
        )
        val scorer = factory.create(context)!!

        val scores = scorer.batchScoreCandidates(candidates)

        assertThat(scores).hasSize(1)
        assertThat(scores[0].getTypedScore()).isEqualTo(CandidateScore.Score.Known(0.0))
    }

    @Test
    fun `scoreCandidates returns empty list for empty candidates`() {
        val anchorProduct = createRankingProduct("p_anchor")
        val context = createMockContext(anchorProduct)
        val factory = LayoutInferenceVisionV21ScoringModel.Factory(
            inferencePipelineServiceClient = mockInferencePipelineServiceClient,
        )
        val scorer = factory.create(context)!!

        val scores = scorer.batchScoreCandidates(listOf())

        assertThat(scores).isEmpty()
    }

    private fun createMockContext(currentProduct: RankingProduct): MoreFromBrandRankingContext {
        val mockFeaturesContext = mockk<MoreFromBrandFeaturesContext>()
        every { mockFeaturesContext.currentProduct } returns currentProduct
        val mockContext = mockk<MoreFromBrandRankingContext>()
        every { mockContext.getFeaturesContext() } returns mockFeaturesContext
        return mockContext
    }

    private fun createRankingProduct(tokenId: String): RankingProduct {
        return RankingProduct(
            token = tokenId.toToken<PRODUCT>(),
            brandToken = "b_brand".toToken<BRAND>(),
            name = "Product",
            description = "",
            productState = Product.State.FOR_SALE,
            taxonomyTypeName = null,
            taxonomyTypeToken = null,
            newScore = 0L,
            downrankScoreV3 = DownrankScore(0L),
            downrankScoreEu = DownrankScore(0L),
            pricingDownrankScore = DownrankScore(0L),
            maxOptionWholesalePriceUsdCents = 10_00L,
            maxOptionRetailPriceUsdCents = null,
            firstPurchasableAt = null,
            createdAt = 0L,
            attributeValues = listOf(),
            searchableAttributeValues = listOf(),
            pricingDownrankPenalized = false,
            catalogVerificationRefusalDownrank = false,
            descriptionKeyWords = null,
            sellThroughRate = null,
            visionLabels = null,
            candidateIndex = -1,
            retrievalSourceRank = mapOf("retrievalSource" to -1),
            gtins = setOf(),
            isCounterfeit = false,
            isDuplicate = false,
        )
    }
}
