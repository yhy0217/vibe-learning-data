package com.faire.layout.ranking.models

import com.faire.address.Continent
import com.faire.core.http.safeExecute
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.inference.generated.callers.PytorchRetailerBrandCosineSimilarityCaller
import com.faire.layout.ranking.LayoutInferenceCandidateScoringModel
import com.faire.proto.inference.pipeline.services.InferencePipelineServiceClient
import com.faire.proto.inference.pipeline.types.InferencePipelineResponse
import com.faire.ranking.RankingBrand
import com.faire.ranking.isNewBrand
import com.faire.ranking.models.BrandRecommendationScorer
import com.faire.ranking.models.BrandRecommendationScorer.RETAILER_BRAND_MULTI_TOWER_EMBEDDING_V1_DOT_PRODUCT
import com.faire.ranking.models.BrandRecommendationScorer.RETAILER_BRAND_MULTI_TOWER_EMBEDDING_V2_DOT_PRODUCT_WITH_MAYBE_FALLBACK
import com.faire.recommendations.RecommenderRetailer
import com.faire.retailers.StyleQuizStoreTypeFetcher
import com.faire.search.ranking.model.candidatescore.CandidateScore
import com.faire.search.ranking.model.candidatescore.ModelCandidateScore
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val nonZeroDefaultScores = mapOf(
    RETAILER_BRAND_MULTI_TOWER_EMBEDDING_V1_DOT_PRODUCT to -100.0,
    RETAILER_BRAND_MULTI_TOWER_EMBEDDING_V2_DOT_PRODUCT_WITH_MAYBE_FALLBACK to -100.0,
)

private const val DEFAULT_SCORE = 0.0

@TagProductArea(ProductArea.DISCOVERY_RECOMMENDATIONS)
class HomepageBrandScorer(
    private val scorer: BrandRecommendationScorer,
    private val retailer: RecommenderRetailer,
    private val inferencePipelineServiceClient: InferencePipelineServiceClient,
    private val requestId: String,
    private val storeType: String?,
    private val clock: Clock,
) : LayoutInferenceCandidateScoringModel<RankingBrand>() {
    override fun scoreCandidates(candidates: List<RankingBrand>): List<ModelCandidateScore> {
        val request = PytorchRetailerBrandCosineSimilarityCaller.createRequest(
            is_logged_in_metric_label = true,
            surface_metric_label = null,
            request_id = requestId,
            promoted_type = "ORGANIC",
            is_retailer_logged_out = false,
            retailer_continent = Continent.getContinentFromCountry(retailer.country),
            retailer_country = retailer.country,
            retailer_token = retailer.token.id,
            store_type = storeType,
            items = candidates.map { candidate ->
                PytorchRetailerBrandCosineSimilarityCaller.RequestItem(
                    brand_token = candidate.token.id,
                    is_new_brand = candidate.isNewBrand(clock.currentDateTime()),
                )
            },
        )

        val response = inferencePipelineServiceClient.PytorchRetailerBrandCosineSimilarity().safeExecute(request) { _, _ ->
            InferencePipelineResponse()
        }

        val responseItemsByBrandToken = PytorchRetailerBrandCosineSimilarityCaller.unpackResponse(response)
            .associateBy { it.brand_token }

        return candidates.map { candidate ->
            val responseItem = responseItemsByBrandToken[candidate.token]

            val score = when (scorer) {
                RETAILER_BRAND_MULTI_TOWER_EMBEDDING_V1_DOT_PRODUCT,
                -> responseItem?.retailer_brand_multi_tower_embedding_v1_dot_product
                RETAILER_BRAND_MULTI_TOWER_EMBEDDING_V2_DOT_PRODUCT_WITH_MAYBE_FALLBACK,
                -> responseItem?.retailer_brand_multi_tower_embedding_v2_dot_product_with_maybe_fallback
            }

            ModelCandidateScore(
                typedScore = CandidateScore.Score.Known(score ?: nonZeroDefaultScores[scorer] ?: DEFAULT_SCORE),
                modelName = getName(),
            )
        }
    }

    override fun getName(): String {
        return "PytorchRetailerBrandCosineSimilarityModel"
    }

    override fun getFinalModelFeatures(enableDsl: Boolean): Set<String> {
        return setOf(scorer.finalModelFeatureName)
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val inferencePipelineServiceClient: InferencePipelineServiceClient,
        private val styleQuizStoreTypeFetcher: StyleQuizStoreTypeFetcher,
        private val clock: Clock,
    ) {
        fun create(
            requestId: String,
            scorer: BrandRecommendationScorer,
            retailer: RecommenderRetailer,
        ): HomepageBrandScorer {
            return HomepageBrandScorer(
                scorer = scorer,
                retailer = retailer,
                inferencePipelineServiceClient = inferencePipelineServiceClient,
                requestId = requestId,
                storeType = styleQuizStoreTypeFetcher.getStyleQuizStoreType(retailer.token),
                clock = clock,
            )
        }
    }
}
