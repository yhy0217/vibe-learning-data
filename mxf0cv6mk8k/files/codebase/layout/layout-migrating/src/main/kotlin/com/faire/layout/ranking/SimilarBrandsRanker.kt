package com.faire.layout.ranking

import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.layout.pipeline.PipelineTestJobPublisher
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.LocaleKey
import com.faire.ranking.RankingBrand
import com.faire.ranking.RankingSessionData
import com.faire.recommendations.RecommenderRetailer
import com.faire.search.ranking.RealTimeRankingResponseWithMetaData
import com.faire.search.ranking.job.FeaturesComputeJob
import com.faire.search.ranking.job.FeaturesComputeJobPublisher
import com.faire.search.ranking.model.CandidateScoringModel
import com.faire.search.ranking.model.CandidateScoringModelFactory
import com.faire.search.ranking.model.transform.CandidateSetTransformer
import com.faire.search.ranking.recording.ImpressionFeatures
import com.faire.search.ranking.recording.ImpressionFeaturesRecorder
import com.faire.search.ranking.systems.RankingSource
import com.faire.search.ranking.systems.brandbased.BrandPageBrandCarouselTransformerFactory
import com.faire.search.ranking.systems.brandbased.brandpagebrandcarousel.BrandPageBrandCarouselRankingContext
import com.faire.search.ranking.systems.brandbased.brandpagebrandcarousel.RealTimeBrandPageBrandCarouselRanker
import com.faire.search.recording.RawRankingCandidatesRecorder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

private const val MAX_BRANDS_TO_TAKE = 50

private val logger = Logger.getLogger(ProductArea.RANKING)

/**
 * Retrieve brand page brand carousel ranking results and log impressions
 */
@Singleton
class SimilarBrandsRanker @Inject internal constructor(
    private val candidateScoringModelFactory:
    CandidateScoringModelFactory<BrandPageBrandCarouselRankingContext, RankingBrand>,
    private val brandPageBrandCarouselTransformerFactory: BrandPageBrandCarouselTransformerFactory,
    private val realTimeBrandPageBrandCarouselRankerFactory: RealTimeBrandPageBrandCarouselRanker.Factory,
    private val impressionFeaturesRecorder: ImpressionFeaturesRecorder,
    private val impressionFeaturesFactory: ImpressionFeatures.Factory,
    private val similarBrandsRankingContextFactory: SimilarBrandsRankingContextFactory,
    private val featuresComputeJobPublisher: FeaturesComputeJobPublisher,
    private val rawRankingCandidatesRecorder: RawRankingCandidatesRecorder,
    private val pipelineTestJobPublisher: PipelineTestJobPublisher,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    @CurrentUser private val currencyLocaleKeyProvider: ActionScoped<CurrencyLocaleKey>,
) {

    private fun getRankingResponse(
        sourceName: String,
        retailer: RecommenderRetailer?,
        brands: List<RankingBrand>,
        currentBrand: RankingBrand,
        candidateScorer: CandidateScoringModel<RankingBrand>?,
        candidateSetTransformer: CandidateSetTransformer<RankingBrand>?,
        requestId: String,
    ): RealTimeRankingResponseWithMetaData<RankingBrand> {
        val context = similarBrandsRankingContextFactory.create(
            sourceName,
            retailer?.let { RankingSessionData.RankingSessionDataRetailer.fromRecommenderRetailer(it) },
            brands,
            currentBrand,
            candidateScorer,
            candidateSetTransformer,
            requestId = requestId,
        )

        val ranker = realTimeBrandPageBrandCarouselRankerFactory.create(
            scorerFactory = candidateScoringModelFactory,
            brandPageBrandCarouselTransformerFactory = brandPageBrandCarouselTransformerFactory,
        )

        pipelineTestJobPublisher.maybePublishJob(
            context.requestId,
            context,
        )

        return ranker.rankResults(context)
    }

    /**
     * Rank the results, and also log the impression features so that a future model can
     * get trained based on them.  This requires a request id so that the feature logs can get
     * joined to the impression logs in the future.  Also we only want to log the features for the brands which actually
     * end up getting impressions so the parameter brandsToTake controls how many items are returned from the head
     * of the ranked list, and only these items get impressions logged.
     * @param requestId the request id needed for logging the impressions
     * @param sourceName a name for this instance of realtime ranking (e.g., "search", "catnav") this just appears
     * in the feature logs so we know where they came from.
     * @param retailer the retailer for whom personalization is happening.
     * @param products: the products to rank
     * @param currentProduct: the product whose page the carousel will be displayed on
     * @param productsToTake how many products to take out of the ranked list (i.e., how many impressions there will be)
     * NOTE: productsToTake must be <= 50 otherwise we will hose kinesis logging -- and throw an exception.
     * see: RealProductCarouselRanker.MAX_PRODUCTS_TO_TAKE
     * @param candidateScorer optionally override the ranking model with a user speficied one (currently the default
     * model doesnt do anything).
     * @param candidateSetTransformer optionally override the second pass of the ranking procedure.
     * @param logFeatureImpressions optionally not record impressions when method is called through an email data provider
     */
    fun rankResultsAndLogImpressions(
        requestId: String,
        sourceName: String,
        retailer: RecommenderRetailer?,
        brands: List<RankingBrand>,
        currentBrand: RankingBrand,
        brandsToTake: Int,
        candidateScorer: CandidateScoringModel<RankingBrand>? = null,
        candidateSetTransformer: CandidateSetTransformer<RankingBrand>? = null,
        logFeatureImpressions: Boolean = true,
    ): List<RankingBrand> {
        val shouldRecordImpressions = brandsToTake <= MAX_BRANDS_TO_TAKE

        if (!shouldRecordImpressions) {
            logger.error(
                "brandsToTake should to be less than $MAX_BRANDS_TO_TAKE to protect impression logging, got " +
                    "$brandsToTake",
            )
        }

        val rankingResponse = getRankingResponse(
            sourceName,
            retailer,
            brands,
            currentBrand,
            candidateScorer,
            candidateSetTransformer,
            requestId,
        )

        val impressions = rankingResponse.getSortedCandidates().reversed().take(brandsToTake)

        if (shouldRecordImpressions && logFeatureImpressions) {
            impressionFeaturesRecorder.record(
                impressionFeaturesFactory.fromRankingResponseWithSampling(
                    requestId = requestId,
                    realTimeRankingResponse = rankingResponse,
                    impressionIdentifiers = impressions.map { it.token.id },
                ),
            )

            val rankingContextMetaData = rankingResponse.rankingContextMetaData
            if (rankingContextMetaData != null) {
                val candidateIdentifierSet = impressions.mapToSet { it.token }
                featuresComputeJobPublisher.publish(
                    listOf(
                        FeaturesComputeJob(
                            requestId = requestId,
                            rankingContextMetaData = rankingContextMetaData.copy(
                                brandTokens = rankingContextMetaData.brandTokens?.filter { it in candidateIdentifierSet },
                            ),
                            modelFeatures = rankingResponse.modelFeatures,
                            localeKey = localeKeyProvider.get(),
                            currencyLocaleKey = currencyLocaleKeyProvider.get(),
                        ),
                    ),
                )
            }
        }

        if (requestId.isNotEmpty()) {
            rawRankingCandidatesRecorder.recordRankingBrands(
                rootRequestId = requestId,
                serviceRequestId = null,
                source = RankingSource.SIMILAR_BRANDS_CAROUSEL,
                realTimeRankingResponse = rankingResponse,
            )
        }

        return impressions
    }
}
