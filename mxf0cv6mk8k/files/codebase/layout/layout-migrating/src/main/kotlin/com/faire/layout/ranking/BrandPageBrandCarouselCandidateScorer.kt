package com.faire.layout.ranking

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.machine_learning.ModelSettings
import com.faire.core.machine_learning.xgboost.XGBoostModelProvider
import com.faire.ranking.RankingBrand
import com.faire.search.ranking.model.CandidateScoringCompoundModel
import com.faire.search.ranking.model.CandidateScoringModel
import com.faire.search.ranking.model.CandidateScoringModelFactory
import com.faire.search.ranking.model.candidatescore.CandidateScore
import com.faire.search.ranking.model.candidatescore.ModelCandidateScore
import com.faire.search.ranking.model.candidatescore.XGBoostCandidateScoringModel
import com.faire.search.ranking.systems.brandbased.brandpagebrandcarousel.BrandPageBrandCarouselRankingContext
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PERSONALIZATION)

/**
 * CandidateScoringCompoundModel for Brand page Brand Carousel.
 */
class BrandPageBrandCarouselCandidateScorer(
    private val model: CandidateScoringModel<RankingBrand>?,
    private val scoringBatchSize: Int,
) : CandidateScoringCompoundModel<RankingBrand>() {
    override fun getSubModels(): List<CandidateScoringModel<RankingBrand>> {
        if (model == null) {
            logger.error("Model for similar brand ranker is null")
        }

        return listOfNotNull(model)
    }

    override fun getName(): String {
        return MODEL_NAME
    }

    companion object {
        const val MODEL_NAME = "SIMILAR_BRANDS_MODEL_RANKING"
    }

    override fun scoringBatchSize(): Int {
        return scoringBatchSize
    }

    override fun batchScoreCandidates(
        candidates: List<RankingBrand>,
    ): List<ModelCandidateScore> {
        val model = getSubModels().singleOrNull()
        val modelName = getName()
        return model?.batchScoreCandidates(candidates)
            ?.map { candidateScore ->
                ModelCandidateScore(
                    typedScore = candidateScore.getTypedScore(),
                    modelName = modelName,
                    subModelScores = listOf(candidateScore),
                )
            }
            ?: candidates.map {
                ModelCandidateScore(
                    // TODO (Travis) - This should use Unknown
                    CandidateScore.Score.Known(0.0),
                    modelName,
                    listOf(),
                )
            }
    }
}

@Singleton
class BrandPageBrandCarouselCandidateScorerFactory @Inject internal constructor(
    private val settings: Settings,
    private val xgBoostModelProvider: XGBoostModelProvider,
    private val consolidatedBrandRankerDlV1AssignmentResolver: ConsolidatedBrandRankerDlV1AssignmentResolver,
    private val inferenceConsolidatedBrandRankerDeepLearningV0ScoringModelFactory:
    LayoutInferenceConsolidatedBrandRankerDeepLearningV0ScoringModel.Factory,
    private val inferenceConsolidatedBrandRankerDeepLearningV1ScoringModelFactory:
    LayoutInferenceConsolidatedBrandRankerDeepLearningV1ScoringModel.Factory,
) : CandidateScoringModelFactory<BrandPageBrandCarouselRankingContext, RankingBrand> {
    override fun createFromContext(context: BrandPageBrandCarouselRankingContext): CandidateScoringModel<RankingBrand> {
        /**
         * Logged-in's use the consolidated ranking model while the logged-out's use the fall-back
         */
        val retailerToken = context.getFeaturesContext().rankingSessionData.retailerToken
        val model = when {
            retailerToken == null -> {
                val xgBoostModel = xgBoostModelProvider.get(settings.get(ModelSettings.BYML_RTR_MODEL_V2))
                if (xgBoostModel == null) {
                    logger.error("fallback xgBoostModel for similar brand ranker is null")
                }
                xgBoostModel?.let { XGBoostCandidateScoringModel(it) }
            }
            consolidatedBrandRankerDlV1AssignmentResolver.isEnabled(retailerToken) ->
                inferenceConsolidatedBrandRankerDeepLearningV1ScoringModelFactory.create(
                    context = context,
                    promotedType = "ORGANIC",
                    isLoggedInMetricLabel = true,
                    surfaceMetricLabel = "BrandPageCarousel",
                )
            else -> inferenceConsolidatedBrandRankerDeepLearningV0ScoringModelFactory.create(
                context = context,
                promotedType = "ORGANIC",
                isLoggedInMetricLabel = true,
                surfaceMetricLabel = "BrandPageCarousel",
            )
        }
        val scoringBatchSize = if (retailerToken != null) {
            settings.get(ModelSettings.RANKING_PDP_CAROUSELS_SAGEMAKER_BATCH_SIZE)
        } else {
            100
        }

        return BrandPageBrandCarouselCandidateScorer(
            model = model,
            scoringBatchSize = scoringBatchSize,
        )
    }
}
