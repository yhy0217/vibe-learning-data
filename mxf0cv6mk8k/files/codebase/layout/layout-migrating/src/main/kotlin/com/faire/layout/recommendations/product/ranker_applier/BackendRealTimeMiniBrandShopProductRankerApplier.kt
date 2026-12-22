package com.faire.layout.recommendations.product.ranker_applier

import com.faire.common.RetailerToken
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.CurrentUser
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.pipeline.PipelineTestJobPublisher
import com.faire.layout.product_page.MoreFromBrandRecommendationService.Companion.MORE_FROM_BRAND_RECOMMENDATIONS_SOURCE
import com.faire.layout.ranking.fromLayoutBrand
import com.faire.layout.ranking.fromLayoutProduct
import com.faire.layout.ranking.pipeline.BackendNuxFeaturesComputeJobPublisher
import com.faire.layout.ranking.systems.productbased.morefrombrand.MoreFromBrandRankingContext
import com.faire.layout.ranking.systems.productbased.morefrombrand.RealTimeMoreFromBrandRanker
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.LocaleKey
import com.faire.product.ProductPriceProvider
import com.faire.ranking.RankingBrand
import com.faire.ranking.RankingProduct
import com.faire.recommendations.activity.UserInteractionLogger
import com.faire.recommendations.recommenders.product.ranker_applier.RealTimeMiniBrandShopProductRankerApplier
import com.faire.search.ranking.job.FeaturesComputeJob
import com.faire.search.ranking.job.FeaturesComputeJobPublisher
import com.faire.search.ranking.recording.ImpressionFeatures
import com.faire.search.ranking.recording.ImpressionFeaturesRecorder
import com.faire.search.ranking.systems.RankingSource
import com.faire.search.recording.RawRankingCandidatesRecorder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

class BackendRealTimeMiniBrandShopProductRankerApplier(
    private val realTimeMoreFromBrandRanker: RealTimeMoreFromBrandRanker,
    private val moreFromBrandRankingContextFactory: MoreFromBrandRankingContext.Factory,
    private val userInteractionLogger: UserInteractionLogger,
    private val featuresComputeJobPublisher: FeaturesComputeJobPublisher,
    private val pipelineTestJobPublisher: PipelineTestJobPublisher,
    private val nuxFeaturesComputeJobPublisher: BackendNuxFeaturesComputeJobPublisher,
    private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val currencyLocaleKeyProvider: ActionScoped<CurrencyLocaleKey>,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val sourceProductToken: Token<PRODUCT>,
    private val requestId: String,
    private val impressionFeaturesRecorder: ImpressionFeaturesRecorder,
    private val impressionFeaturesFactory: ImpressionFeatures.Factory,
    private val rawRankingCandidatesRecorder: RawRankingCandidatesRecorder,
    private val productPriceProvider: ProductPriceProvider,
    private val retailerTokenProvider: ActionScopedOptional<RetailerToken>,
) : RealTimeMiniBrandShopProductRankerApplier {
    override fun rank(
        rawEntities: List<Token<PRODUCT>>,
        sourceName: String,
    ): List<Token<PRODUCT>> {
        val sourceProduct = layoutEntitiesProvider.getLayoutProduct(sourceProductToken)
        val sourceBrand = layoutEntitiesProvider.getLayoutBrand(sourceProduct.brandToken!!.toToken())
        val products = layoutEntitiesProvider.getLayoutProducts(rawEntities)
        val context = moreFromBrandRankingContextFactory.create(
            products = products.map { product ->
                RankingProduct.fromLayoutProduct(
                    layoutProduct = product,
                    productPriceProvider = productPriceProvider,
                )
            },
            brand = RankingBrand.Companion.fromLayoutBrand(sourceBrand),
            currentProduct = RankingProduct.fromLayoutProduct(sourceProduct, productPriceProvider),
            retailer = retailerTokenProvider.getIfInScope()?.let { retailerToken ->
                layoutEntitiesProvider.getLayoutRetailer(retailerToken.token)
            },
            userInteractionLog = userInteractionLogger.getUserInteractions(),
            sourceName = sourceName,
            enableNuxFeaturesContext = true,
            requestId = requestId,
        )
        pipelineTestJobPublisher.maybePublishJob(
            context.requestId,
            context,
        )
        val response = realTimeMoreFromBrandRanker.rankResults(
            context = context,
        )
        nuxFeaturesComputeJobPublisher.maybePublishJob(context)

        // need reversed since getSortedCandidates return candidates in increasing order of score
        val rankedCandidates = response.getSortedCandidates().reversed()
        val rankingContextMetaData = response.rankingContextMetaData
        if (rankingContextMetaData != null) {
            val impressionFeatures = impressionFeaturesFactory.fromRankingResponseWithSampling(
                requestId = requestId,
                realTimeRankingResponse = response,
                impressionIdentifiers = rankedCandidates.map { it.getIdentifier() },
            )
            impressionFeaturesRecorder.record(impressionFeatures)
            featuresComputeJobPublisher.publish(
                listOfNotNull(
                    FeaturesComputeJob.fromProductsRealTimeRankingResponse(
                        requestId = requestId,
                        candidateIdentifierSet = rankedCandidates.mapToSet { it.getIdentifier() },
                        realTimeRankingResponse = response,
                        localeKey = localeKeyProvider.get(),
                        currencyLocaleKey = currencyLocaleKeyProvider.get(),
                    ),
                ),
            )
            if (sourceName == MORE_FROM_BRAND_RECOMMENDATIONS_SOURCE) {
                rawRankingCandidatesRecorder.recordRankingProduct(
                    rootRequestId = requestId,
                    serviceRequestId = null,
                    source = RankingSource.MORE_FROM_BRAND,
                    promotedBy = null,
                    realTimeRankingResponse = response,
                )
            }
        }

        return rankedCandidates.map { it.token }
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val realTimeMoreFromBrandRanker: RealTimeMoreFromBrandRanker,
        private val moreFromBrandRankingContextFactory: MoreFromBrandRankingContext.Factory,
        private val userInteractionLogger: UserInteractionLogger,
        private val featuresComputeJobPublisher: FeaturesComputeJobPublisher,
        private val pipelineTestJobPublisher: PipelineTestJobPublisher,
        private val nuxFeaturesComputeJobPublisher: BackendNuxFeaturesComputeJobPublisher,
        @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
        @CurrentUser private val currencyLocaleKeyProvider: ActionScoped<CurrencyLocaleKey>,
        private val layoutEntitiesProvider: LayoutEntitiesProvider,
        private val impressionFeaturesRecorder: ImpressionFeaturesRecorder,
        private val impressionFeaturesFactory: ImpressionFeatures.Factory,
        private val rawRankingCandidatesRecorder: RawRankingCandidatesRecorder,
        private val productPriceProvider: ProductPriceProvider,
        private val retailerTokenProvider: ActionScopedOptional<RetailerToken>,
    ) : RealTimeMiniBrandShopProductRankerApplier.Factory {
        override fun create(
            audience: Unit,
            data: RealTimeMiniBrandShopProductRankerApplier.RealTimeMiniBrandShopProductRankerApplierData,
        ): RealTimeMiniBrandShopProductRankerApplier {
            return BackendRealTimeMiniBrandShopProductRankerApplier(
                realTimeMoreFromBrandRanker,
                moreFromBrandRankingContextFactory,
                userInteractionLogger,
                featuresComputeJobPublisher,
                pipelineTestJobPublisher,
                nuxFeaturesComputeJobPublisher,
                localeKeyProvider,
                currencyLocaleKeyProvider,
                layoutEntitiesProvider,
                data.sourceProductToken,
                data.requestId,
                impressionFeaturesRecorder,
                impressionFeaturesFactory,
                rawRankingCandidatesRecorder,
                productPriceProvider,
                retailerTokenProvider,
            )
        }
    }
}
