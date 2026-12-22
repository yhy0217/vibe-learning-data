package com.faire.layout.ranking.systems.productbased.morefrombrand.model

import com.faire.core.session.SessionDataProvider
import com.faire.layout.ranking.systems.productbased.morefrombrand.MoreFromBrandRankingContext
import com.faire.proto.settings.VisionV2BlendingConfig
import com.faire.ranking.RankingProduct
import com.faire.search.ranking.model.CandidateSet
import com.faire.search.ranking.model.candidatescore.CandidateScore
import com.faire.search.ranking.model.candidatescore.ReplacingCandidateScore
import com.faire.search.ranking.model.transform.CandidateSetTransformer
import com.faire.search.ranking.model.transform.CandidateSetTransformerFactory
import com.faire.search.ranking.model.transform.IdentityCandidateSetTransformer
import com.faire.search.settings.CoreSearchQueryUnderstandingAndRetrievalSetting.VISION_V2_1_IN_FBT_260702
import com.faire.search.settings.CoreSearchQueryUnderstandingAndRetrievalSetting.VISION_V2_1_IN_PDP_260330
import com.faire.search.settings.CoreSearchQueryUnderstandingAndRetrievalSetting.VISION_V2_1_PDP_VALUE_MODEL_CONFIG
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.math.exp
import kotlin.math.ln

internal class MoreFromBrandVisualRelevancePenaltyBoostTransformer(
    private val config: VisionV2BlendingConfig,
    private val visionScorerName: String = LayoutInferenceVisionV21ScoringModel.VISION_V21_SCORER_NAME,
) : CandidateSetTransformer<RankingProduct> {
    override fun transform(candidateSet: CandidateSet<RankingProduct>): CandidateSet<RankingProduct> {
        val firstCandidateScore = candidateSet.firstOrNull()?.value
        val subModuleScores = firstCandidateScore?.getSubModelScores()

        if (subModuleScores == null || !subModuleScores.any { it.getName() == visionScorerName }) {
            return candidateSet
        }

        val allCandidatesHaveRequiredScores = candidateSet.all { (_, originalScore) ->
            val subModelScoresForCandidate = originalScore.getSubModelScores()
            val visionModuleScore = subModelScoresForCandidate.firstOrNull { it.getName() == visionScorerName }
                ?: return@all false

            val calibratedScore = originalScore.getTypedScore()
            if (calibratedScore !is CandidateScore.Score.Known) {
                return@all false
            }

            val visionScore = visionModuleScore.getTypedScore()
            if (visionScore !is CandidateScore.Score.Known) {
                return@all false
            }

            true
        }

        if (!allCandidatesHaveRequiredScores) {
            return candidateSet
        }

        val intercept = config.coefficients["INTERCEPT"] ?: 0.0
        val rankerBeta = config.coefficients["RANKER_BETA"] ?: 1.0
        val visionBeta = config.coefficients["VISION_BETA"] ?: 0.0

        val newScores = candidateSet.associate { (candidate, originalScore) ->
            val visionModuleScore = originalScore.getSubModelScores()
                .first { it.getName() == visionScorerName }

            val calibratedProbability = (originalScore.getTypedScore() as CandidateScore.Score.Known).score
            val visionV2Score = (visionModuleScore.getTypedScore() as CandidateScore.Score.Known).score

            val logitCalibrated = probabilityToLogit(calibratedProbability)
            val blendedLogit = intercept + rankerBeta * logitCalibrated + visionBeta * visionV2Score
            val newScore = 1.0 / (1.0 + exp(-blendedLogit))

            candidate to ReplacingCandidateScore(
                originalScore,
                "VisualRelevancePenaltyBoost",
                CandidateScore.Score.Known(newScore),
            )
        }

        return CandidateSet(newScores)
    }

    private fun probabilityToLogit(probability: Double): Double {
        val clippedProbability = probability.coerceIn(1e-4, 1.0 - 1e-4)
        return ln(clippedProbability / (1.0 - clippedProbability))
    }
}

@Singleton
internal class MoreFromBrandVisualRelevancePenaltyBoostTransformerFactory @Inject constructor(
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
) : CandidateSetTransformerFactory<MoreFromBrandRankingContext, RankingProduct> {
    override fun createFromContext(
        context: MoreFromBrandRankingContext,
    ): CandidateSetTransformer<RankingProduct> {
        val sessionData = sessionDataProvider.get()
        val isV21Enabled = sessionData != null && (
            settings.getAndRecordAssignment(sessionData, VISION_V2_1_IN_PDP_260330) ||
                settings.getAndRecordAssignment(sessionData, VISION_V2_1_IN_FBT_260702)
            )

        if (!isV21Enabled) {
            return IdentityCandidateSetTransformer()
        }

        val config = settings.get(VISION_V2_1_PDP_VALUE_MODEL_CONFIG)

        return MoreFromBrandVisualRelevancePenaltyBoostTransformer(
            config = config,
            visionScorerName = LayoutInferenceVisionV21ScoringModel.VISION_V21_SCORER_NAME,
        )
    }
}
