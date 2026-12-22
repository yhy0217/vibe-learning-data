package com.faire.layout.ranking.systems.productbased.morefrombrand.model

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.machine_learning.ModelSettings
import com.faire.core.session.SessionDataProvider
import com.faire.layout.ranking.LayoutInferenceConsolidatedRankerDLV1ScoringModel
import com.faire.layout.ranking.LayoutInferenceConsolidatedRankerDLV2ScoringModel
import com.faire.layout.ranking.LayoutInferenceConsolidatedRankerV2ScoringModel
import com.faire.layout.ranking.systems.productbased.morefrombrand.MoreFromBrandRankingContext
import com.faire.ranking.RankingProduct
import com.faire.search.ranking.model.CandidateScoringCompoundModel
import com.faire.search.ranking.model.CandidateScoringModel
import com.faire.search.ranking.model.candidatescore.CandidateScore
import com.faire.search.ranking.model.candidatescore.ModelCandidateScore
import com.faire.search.settings.CoreSearchQueryUnderstandingAndRetrievalSetting
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SEARCH)

class MoreFromBrandCandidateScorer(
    private val conversionGivenImpressionModel: CandidateScoringModel<RankingProduct>?,
    private val visionScorer: CandidateScoringModel<RankingProduct>?,
    private val scoringBatchSize: Int,
) : CandidateScoringCompoundModel<RankingProduct>() {
    override fun getSubModels(): List<CandidateScoringModel<RankingProduct>> {
        if (conversionGivenImpressionModel == null) {
            logger.error("Product search conversion model is null")
        }

        return listOfNotNull(conversionGivenImpressionModel, visionScorer)
    }

    override fun getName(): String {
        return "MORE_FROM_BRAND_FIRST_PASS"
    }

    override fun scoringBatchSize(): Int {
        return scoringBatchSize
    }

    override fun batchScoreCandidates(candidates: List<RankingProduct>):
        List<ModelCandidateScore> {
        val cvrModel = conversionGivenImpressionModel
        val modelName = getName()
        val fallbackScores by lazy {
            candidates.map {
                ModelCandidateScore(
                    typedScore = CandidateScore.Score.Known(0.0),
                    modelName = modelName,
                    subModelScores = listOf(),
                )
            }
        }

        val cvrScores = cvrModel?.batchScoreCandidates(candidates) ?: return fallbackScores

        if (visionScorer == null) {
            return cvrScores.map { subModelScore ->
                ModelCandidateScore(
                    typedScore = subModelScore.getTypedScore(),
                    modelName = modelName,
                    subModelScores = listOf(subModelScore),
                )
            }
        }

        val visionScores = visionScorer.batchScoreCandidates(candidates)

        return cvrScores.zip(visionScores) { cvrScore, visionScore ->
            ModelCandidateScore(
                typedScore = cvrScore.getTypedScore(),
                modelName = modelName,
                subModelScores = listOf(cvrScore, visionScore),
            )
        }
    }
}

@Singleton
class RealMoreFromBrandCandidateScorerFactory @Inject internal constructor(
    private val inferenceConsolidatedRankerV2ScoringModelFactory:
    LayoutInferenceConsolidatedRankerV2ScoringModel.Factory,
    private val inferenceConsolidatedRankerDLV1ScoringModelFactory:
    LayoutInferenceConsolidatedRankerDLV1ScoringModel.Factory,
    private val inferenceConsolidatedRankerDLV2ScoringModelFactory:
    LayoutInferenceConsolidatedRankerDLV2ScoringModel.Factory,
    private val inferenceVisionV21ScoringModelFactory: LayoutInferenceVisionV21ScoringModel.Factory,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
) : MoreFromBrandCandidateScorerFactory {
    override fun createFromContext(context: MoreFromBrandRankingContext): MoreFromBrandCandidateScorer {
        val sessionData = sessionDataProvider.get()
        val isLoggedInMetricLabel = sessionData?.retailerToken != null
        val useInferenceConsolidatedRankingDLV2Model = when {
            sessionData?.retailerToken != null ->
                settings.getAndRecordAssignment(sessionData, ModelSettings.CONSOLIDATED_RANKER_DL_V2_261028)
            sessionData?.isLoggedOut == true && !sessionData.isRobot ->
                settings.getAndRecordAssignment(sessionData, ModelSettings.LOGGED_OUT_CONSOLIDATED_RANKER_DL_V2_261029)
            else -> false
        }
        val useInferenceConsolidatedRankingDLV1Model = when {
            useInferenceConsolidatedRankingDLV2Model -> false
            sessionData?.retailerToken != null -> true
            else -> false
        }

        val moreFromBrandModel = if (useInferenceConsolidatedRankingDLV2Model) {
            inferenceConsolidatedRankerDLV2ScoringModelFactory.create(
                context = context,
                promotedType = "ORGANIC",
                isLoggedInMetricLabel = isLoggedInMetricLabel,
                surfaceMetricLabel = context.getSource(),
            )
        } else if (useInferenceConsolidatedRankingDLV1Model) {
            inferenceConsolidatedRankerDLV1ScoringModelFactory.create(
                context = context,
                promotedType = "ORGANIC",
                isLoggedInMetricLabel = isLoggedInMetricLabel,
                surfaceMetricLabel = context.getSource(),
            )
        } else {
            inferenceConsolidatedRankerV2ScoringModelFactory.create(
                context = context,
                promotedType = "ORGANIC",
                isLoggedInMetricLabel = isLoggedInMetricLabel,
                surfaceMetricLabel = context.getSource(),
            )
        }

        val isV21Enabled = sessionData != null && (
            settings.getAndRecordAssignment(
                sessionData,
                CoreSearchQueryUnderstandingAndRetrievalSetting.VISION_V2_1_IN_PDP_260330,
            ) ||
                settings.getAndRecordAssignment(
                    sessionData,
                    CoreSearchQueryUnderstandingAndRetrievalSetting.VISION_V2_1_IN_FBT_260702,
                )
            )
        val visionScorer = if (isV21Enabled) {
            inferenceVisionV21ScoringModelFactory.create(context)
        } else {
            null
        }

        return MoreFromBrandCandidateScorer(
            conversionGivenImpressionModel = moreFromBrandModel,
            visionScorer = visionScorer,
            scoringBatchSize = settings.get(ModelSettings.RANKING_PDP_CAROUSELS_SAGEMAKER_BATCH_SIZE),
        )
    }
}
