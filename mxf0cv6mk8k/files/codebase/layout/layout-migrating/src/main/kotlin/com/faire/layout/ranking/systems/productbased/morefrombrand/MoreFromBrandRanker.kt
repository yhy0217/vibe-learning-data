package com.faire.layout.ranking.systems.productbased.morefrombrand

import com.faire.layout.pipeline.PipelineTestJobPublisher
import com.faire.layout.ranking.fromLayoutBrand
import com.faire.layout.ranking.pipeline.BackendNuxFeaturesComputeJobPublisher
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.ranking.RankingBrand
import com.faire.ranking.RankingProduct
import com.faire.recommendations.activity.UserInteractionLogger
import com.faire.search.ranking.RealTimeRankingResponseWithMetaData
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class MoreFromBrandRanker @Inject internal constructor(
    private val moreFromBrandRankingContextFactory: MoreFromBrandRankingContext.Factory,
    private val realTimeMoreFromBrandRanker: RealTimeMoreFromBrandRanker,
    private val userInteractionLogger: UserInteractionLogger,
    private val pipelineTestJobPublisher: PipelineTestJobPublisher,
    private val nuxFeaturesComputeJobPublisher: BackendNuxFeaturesComputeJobPublisher,
) {

    private fun getRankingResponse(
        retailer: LayoutRetailer?,
        brand: RankingBrand,
        currentProduct: RankingProduct,
        candidateProducts: List<RankingProduct>,
        requestId: String,
    ): RealTimeRankingResponseWithMetaData<RankingProduct> {
        val userInteractionLog = userInteractionLogger.getUserInteractions()
        val context = moreFromBrandRankingContextFactory.create(
            retailer = retailer,
            brand = brand,
            currentProduct = currentProduct,
            products = candidateProducts,
            userInteractionLog = userInteractionLog,
            enableNuxFeaturesContext = true,
            requestId = requestId,
        )

        pipelineTestJobPublisher.maybePublishJob(
            context.requestId,
            context,
        )
        nuxFeaturesComputeJobPublisher.maybePublishJob(context)
        return realTimeMoreFromBrandRanker.rankResults(context)
    }

    fun rankResults(
        retailer: LayoutRetailer?,
        brand: LayoutBrand,
        currentProduct: RankingProduct,
        candidateProducts: List<RankingProduct>,
        requestId: String,
    ): RealTimeRankingResponseWithMetaData<RankingProduct> {
        return getRankingResponse(
            retailer,
            RankingBrand.fromLayoutBrand(brand),
            currentProduct,
            candidateProducts,
            requestId,
        )
    }
}
