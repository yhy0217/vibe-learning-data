package com.faire.layout.ranking

import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Category
import com.faire.ranking.RankingEntity
import com.faire.ranking.selectRankedCandidates
import com.faire.recommendations.RecommenderRetailer
import com.faire.search.ranking.RealTimeRankingResponseWithMetaData
import com.faire.search.ranking.job.FeaturesComputeJobPublisher
import com.faire.search.ranking.model.CandidateScoringModel
import com.faire.search.ranking.model.transform.CandidateSetTransformer
import com.faire.search.ranking.recording.ImpressionFeatures
import com.faire.search.ranking.recording.ImpressionFeaturesRecorder
import com.faire.settings.RankingSettingV2
import com.faire.settings.Settings
import jakarta.inject.Inject

private val logger = Logger.Companion.getLogger(ProductArea.RANKING)

/**
 * A generic class to rank entities.
 */
@TagProductArea(ProductArea.DISCOVERY_RECOMMENDATIONS)
abstract class AbstractRealTimeCandidateRanker<T : RankingEntity> : RealTimeCandidateRanker<T> {

    @Inject
    lateinit var settings: Settings

    @Inject
    lateinit var impressionFeaturesRecorder: ImpressionFeaturesRecorder

    @Inject
    private lateinit var impressionFeaturesFactory: ImpressionFeatures.Factory

    @Inject
    lateinit var featuresComputeJobPublisher: FeaturesComputeJobPublisher

    /**
     * Get the full ranking response for the given candidates.
     */
    protected abstract fun getRankingResponse(
        sourceName: String,
        retailer: RecommenderRetailer,
        candidates: List<T>,
        category: Category?,
        containerName: String?,
        candidateScorer: CandidateScoringModel<T>?,
        candidateSetTransformer: CandidateSetTransformer<T>?,
        requestId: String?,
    ): RealTimeRankingResponseWithMetaData<T>

    /**
     * Publish a features compute job for the given ranking response and impressions.
     */
    protected abstract fun publishFeaturesComputeJob(
        requestId: String,
        rankingResponse: RealTimeRankingResponseWithMetaData<T>,
        impressions: List<T>,
    )

    /**
     * Rank the results, and also log the impression features so that a future model can
     * get trained based on them. This requires a request id so that the feature logs can get
     * joined to the impression logs in the future. Also we only want to log features for candidates which actually
     * end up getting impressions so the parameter candidatesToTake controls how many items are returned from the head
     * of the ranked list, and only these items get impressions logged.
     * @param sourceName a name for this instance of realtime ranking (e.g., "search", "catnav") this just appears
     * in the feature logs so we know where they came from.
     * @param retailer the retailer for whom personalization is happening.
     * @param candidates the list of categories to rank
     * @param candidatesToTake how many categories to take out of the ranked list
     *        (i.e., how many impressions there will be)
     * NOTE: candidatesToTake must be <= 50 otherwise we will hose kinesis logging -- and throw an exception.
     * @param shouldLogImpressionFeatures whether it should log impression features requests
     * @param requestId the request id needed for logging the impressions
     * @param impressionsLogger a function which will log impressions for the returned categories.
     * @param category optional category that gets used for constructing features (e.g., if the brands are being ranked
     * in the context of a category page etc).
     * @param containerName optional name for whatever container the categories are going to appear in (used for making
     * features like "container_name = market_grid" and stuff.
     * @param candidateScorer optionally override the ranking model with a user speficied one (currently the default
     * model doesnt do anything).
     * @param candidateSetTransformer optionally override the second pass of the ranking procedure.
     * @param minCutoffScore optionally specify the cutoff score for the ranking model, any candidates with a lower score
     * will not be included in the results.
     * @param minCandidatesToTake optionally specify the minimum number of candidates to take, this works together with
     * minCutoffScore to ensure that at least minCandidatesToTake candidates are taken, even if they have a lower score.
     */
    override fun rankResultsAndLogImpressions(
        sourceName: String,
        retailer: RecommenderRetailer,
        candidates: List<T>,
        candidatesToTake: Int,
        shouldLogImpressionFeatures: Boolean,
        requestId: String?,
        impressionsLogger: (List<T>) -> Unit,
        category: Category?,
        containerName: String?,
        candidateScorer: CandidateScoringModel<T>?,
        candidateSetTransformer: CandidateSetTransformer<T>?,
        minCutoffScore: Double?,
        minCandidatesToTake: Int?,
    ): List<T> {
        val maxToLogImpressionFeatures = settings.get(
            RankingSettingV2.MAX_RECOMMENDATIONS_TO_LOG_IMPRESSION_FEATURES_IN_HOMEPAGE,
        )
        val isSafeToLogImpressionFeatures = candidatesToTake <= maxToLogImpressionFeatures
        if (shouldLogImpressionFeatures && !isSafeToLogImpressionFeatures) {
            logger.warn(
                message = """candidatesToTake should to be less than $maxToLogImpressionFeatures to protect impression
            logging, got $candidatesToTake. Features are not logged due to this problem.
                """.trimIndent(),
                metadata = mapOf(
                    "maxToLogImpressionFeatures" to maxToLogImpressionFeatures,
                    "candidatesToTake" to candidatesToTake,
                ),
            )
        }

        if (shouldLogImpressionFeatures && requestId == null) {
            logger.warn(
                "request_id is not provided for impression feature logging",
            )
        }

        val rankingResponse = getRankingResponse(
            sourceName = sourceName,
            retailer = retailer,
            candidates = candidates,
            category = category,
            containerName = containerName,
            candidateScorer = candidateScorer,
            candidateSetTransformer = candidateSetTransformer,
            requestId = requestId,
        )

        val impressions = selectRankedCandidates(
            // need reversed since getSortedCandidates return candidates in increasing order of score
            rankedCandidates = rankingResponse.getSortedCandidates().reversed(),
            candidatesToTake = candidatesToTake,
            minCutoffScore = minCutoffScore,
            minCandidatesToTake = minCandidatesToTake,
            score = { rankingResponse.rankingModelResponse.candidateScoreMap[it.getIdentifier()]?.candidateScore },
        )

        if (shouldLogImpressionFeatures && isSafeToLogImpressionFeatures && requestId != null) {
            impressionFeaturesRecorder.record(
                impressionFeaturesFactory.fromRankingResponseWithSampling(
                    requestId = requestId,
                    realTimeRankingResponse = rankingResponse,
                    impressionIdentifiers = impressions.map { it.getIdentifier() },
                ),
            )

            publishFeaturesComputeJob(requestId, rankingResponse, impressions)
        }

        // log impression request
        impressionsLogger.invoke(impressions)

        return impressions
    }
}
