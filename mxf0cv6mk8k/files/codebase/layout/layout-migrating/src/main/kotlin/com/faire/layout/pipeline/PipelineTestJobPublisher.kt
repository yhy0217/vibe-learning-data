package com.faire.layout.pipeline

import com.faire.address.Continent
import com.faire.common.Randoms
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.ConfigVars
import com.faire.core.env.Env
import com.faire.core.executors.FaireExecutors
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.inference.features.NonFeatureTypes
import com.faire.inference.features.StreamingFeatureStore
import com.faire.layout.InferenceServiceShadowModelConfig
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.LayoutSetting.LAYOUT_INFERENCE_SERVICE_SHADOW_MODELS
import com.faire.layout.ranking.fromLayoutBrand
import com.faire.proto.inference.offline_features.OfflineFloatArrayFeatureName
import com.faire.ranking.RankingBrand
import com.faire.ranking.RankingSessionData
import com.faire.ranking.RankingSessionData.RankingSessionDataRetailer
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.activity.UserInteractionLog
import com.faire.recommendations.activity.UserInteractionLogger
import com.faire.search.queryprocessing.QueryProcessResults
import com.faire.search.ranking.RankingSessionDataFetcher
import com.faire.search.ranking.features.context.CurrentBrandContext
import com.faire.search.ranking.features.context.CurrentProductContext
import com.faire.search.ranking.systems.brandbased.common.BrandRankingContext
import com.faire.search.ranking.systems.productbased.common.ProductRankingContext
import com.faire.settings.ExperimentId
import com.faire.settings.Settings
import com.faire.types.MemoizedComparator
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.INFERENCE_SERVICE)

/**
 * Publishes [TestInferencePipelineJob] to test the pipeline on inference service depending on settings.
 */
@Singleton
class PipelineTestJobPublisher @Inject internal constructor(
    faireExecutors: FaireExecutors,
    env: Env,
    private val jobPublisher: JobPublisher,
    private val randoms: Randoms,
    private val sessionDataProvider: SessionDataProvider,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val streamingFeatureStore: StreamingFeatureStore,
    private val settings: Settings,
    private val configVars: ConfigVars,
    private val rankingSessionDataFetcher: RankingSessionDataFetcher,
    private val userInteractionLogger: UserInteractionLogger,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
) {
    private val inferencePublishingExecutor = if (env.isTest) {
        faireExecutors.newDirectExecutorService(
            executorServiceName = "test-inference-pipeline-publisher-executor-service",
        )
    } else {
        faireExecutors.newVirtualThreadPerTaskExecutor(
            threadNamePrefix = "inference-pipeline-publisher-",
        )
    }

    fun maybePublishJob(
        requestId: String?,
        context: BrandRankingContext<*, *>,
    ) {
        // exclude offline jobs that have empty request ids
        if (requestId.isNullOrEmpty() || context.getCandidates().isEmpty()) {
            return
        }

        val contextSource = context.getSource()
        val candidatesSize = context.getCandidates().size
        if (candidatesSize <= 0) {
            return
        }

        var shadowConfigs: List<InferenceServiceShadowModelConfig>

        try {
            shadowConfigs = settings.get(sessionDataProvider.getOrThrow(), LAYOUT_INFERENCE_SERVICE_SHADOW_MODELS)
                .getOrDefault(
                    contextSource,
                    listOf<InferenceServiceShadowModelConfig>(),
                )
        } catch (e: Exception) {
            // If we can't get the shadow config, we just skip publishing the job
            logger.warn(
                e,
                "InferenceService Shadow Test - cannot get SessionData. " +
                    "Skipping publishing job for context source: $contextSource",
            )
            return
        }

        // Backward compatibility: fall back to configVars if settings don't provide any shadow configs
        if (shadowConfigs.isEmpty() && contextSource == configVars.getString(PipelineTesterConfigKey.TEST_PIPELINE_ON_INFERENCE_SOURCE)) {
            val sampleSize = configVars.getInt(PipelineTesterConfigKey.TEST_PIPELINE_ON_INFERENCE_SERVICE_SAMPLE_SIZE)
            val pipelineName = configVars.getString(PipelineTesterConfigKey.TEST_PIPELINE_ON_INFERENCE_PIPELINE_NAME)
            if (sampleSize > 0 && candidatesSize >= sampleSize && pipelineName.isNotEmpty()) {
                shadowConfigs = listOf(InferenceServiceShadowModelConfig(pipelineName, 1.0, sampleSize))
            }
        }

        val pipelinesToInference = shadowConfigs.filter { shadowConfig ->
            randoms.nextDouble() < shadowConfig.samplingProbability &&
                candidatesSize >= shadowConfig.batchSizeOfAtLeast
        }.toSet()

        for (pipeline in pipelinesToInference) {
            inferencePublishingExecutor.submit {
                val sessionData = context.getFeaturesContext().rankingSessionData
                val lastNuxQuery = sessionData.retailerToken?.id?.let { retailerTokenId ->
                    streamingFeatureStore.getNonFeature(NonFeatureTypes.SearchedQueries, retailerTokenId)
                        ?.searchedQueries
                        ?.firstOrNull()
                        ?.query
                }
                tryPublish {
                    TestInferencePipelineJob(
                        requestId = requestId,
                        rankingProductTokenToDetails = mapOf(),
                        brandTokens = context.getCandidates().asSequence()
                            .sortedWith(MemoizedComparator.createAscending { randoms.nextInt(context.getCandidates().size) })
                            .take(pipeline.batchSizeOfAtLeast)
                            .map { it.token }
                            .toList(),
                        sourceName = contextSource,
                        pipelineName = pipeline.pipelineName,
                        sessionLevelData = TestInferencePipelineJob.SessionLevelData(
                            country = sessionData.country,
                            lastQuery = context.getUserInteractionFeaturesContext().queryProcessResults?.rawQueryText,
                            query = context.getFeaturesContext().queryProcessResults?.getNormalizedQueryText(),
                            retailerToken = sessionData.retailerToken?.id,
                            retailerStoreType = sessionData.retailerStyleQuizStoreType,
                            retailerContinent = Continent.getContinentFromCountry(sessionData.country),
                            retailerState = sessionData.bestAddress?.state,
                            offlineId = sessionData.offlineId?.offlineId,
                            queryRealTimeDCRFV0Embedding = context.getFeaturesContext()
                                .queryProcessResults
                                ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_DCRF_V0_EMBEDDING)
                                ?.get(),
                            queryRealTimeMLRV4Embedding = context.getFeaturesContext()
                                .queryProcessResults
                                ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_DEEP_TEXT_MLR_V4_EMBEDDING)
                                ?.get(),
                            queryRealTimeMLRV5Embedding = context.getFeaturesContext()
                                .queryProcessResults
                                ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_DEEP_TEXT_MLR_V5_EMBEDDING)
                                ?.get(),
                            queryRealTimeMLRV3Embedding = context.getFeaturesContext()
                                .queryProcessResults
                                ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_DEEP_TEXT_MLR_V3_1_EMBEDDING)
                                ?.get(),
                            queryRealTimeQRPV1Embedding = context.getFeaturesContext()
                                .queryProcessResults
                                ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_QRP_V1_EMBEDDING)
                                ?.get(),
                            queryRealTimeVisionV1Embedding = context.getFeaturesContext()
                                .queryProcessResults
                                ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_DEEP_TEXT_VISION_V1_EMBEDDING)
                                ?.get(),
                            retailerBoardProductSet = sessionData.retailerBoardProductSet,
                            retailerCartProductSet = sessionData.retailerCartProductSet,
                            retailerInCartProductSet = sessionData.retailerInCartProductSet,
                            retailerOrderProductSet = sessionData.retailerOrderProductSet,
                            retailerVisitProductSet = sessionData.retailerVisitProductSet,
                            userVisitId = sessionDataProvider.get()?.visitId,
                            userInteractionLog = context.getUserInteractionFeaturesContext().userInteractionLog,
                            retailerClosestFaireStoreType = sessionData.retailerClosestFaireStoreType,
                            retailerCuratedStoreType = sessionData.retailerCuratedStoreType,
                            lastNuxQuery = lastNuxQuery,
                            lastNuxProduct = null,
                            retailerTop10FdBrands = sessionData.retailerTop10FdBrands,
                            rankingCategoryPathIdentifier = context.getFeaturesContext().category?.pathIdentifier
                                ?: context.getUserInteractionFeaturesContext().category?.pathIdentifier,
                            currentProduct = null,
                            entryPointBrandPathIdentifiers = sessionData.retailerEntryPointBrandPathIdentifiers,
                            entryPointProductPathIdentifiers = sessionData.retailerEntryPointProductPathIdentifiers,
                            entryPointBrandToken = sessionData.retailerEntryPointBrand,
                            entryPointProductToken = sessionData.retailerEntryPointProduct,
                            entryPointQuery = sessionData.retailerEntryPointQuery,
                            retailerTop10FdBrandsPathIdentifiers = sessionData.retailerTop10FdBrandsPathIdentifiers,
                            ipAddress = actionScopedRequestInformation.getIfInScope()?.ipAddress,
                            bestAddress = sessionData.bestAddress,
                            currentBrand = (context.getFeaturesContext() as? CurrentBrandContext)?.currentBrand,
                        ),
                    )
                }
            }
        }
    }

    fun maybePublishJob(
        requestId: String?,
        context: ProductRankingContext<*, *>,
    ) {
        if (requestId.isNullOrEmpty() || context.getCandidates().isEmpty()) {
            return
        }

        val contextSource = context.getSource()
        val candidatesSize = context.getCandidates().size
        if (candidatesSize <= 0) {
            return
        }

        var shadowConfigs: List<InferenceServiceShadowModelConfig>

        try {
            shadowConfigs = settings.get(sessionDataProvider.getOrThrow(), LAYOUT_INFERENCE_SERVICE_SHADOW_MODELS)
                .getOrDefault(
                    contextSource,
                    listOf<InferenceServiceShadowModelConfig>(),
                )
        } catch (e: Exception) {
            // If we can't get the shadow config, we just skip publishing the job
            logger.warn(
                e,
                "InferenceService Shadow Test - cannot get SessionData. " +
                    "Skipping publishing job for context source: $contextSource",
            )
            return
        }

        // Backward compatibility: fall back to configVars if settings don't provide any shadow configs
        if (shadowConfigs.isEmpty() && contextSource == configVars.getString(PipelineTesterConfigKey.TEST_PIPELINE_ON_INFERENCE_SOURCE)) {
            val sampleSize = configVars.getInt(PipelineTesterConfigKey.TEST_PIPELINE_ON_INFERENCE_SERVICE_SAMPLE_SIZE)
            val pipelineName = configVars.getString(PipelineTesterConfigKey.TEST_PIPELINE_ON_INFERENCE_PIPELINE_NAME)
            if (sampleSize > 0 && candidatesSize >= sampleSize && pipelineName.isNotEmpty()) {
                shadowConfigs = listOf(InferenceServiceShadowModelConfig(pipelineName, 1.0, sampleSize))
            }
        }

        val pipelinesToInference = shadowConfigs.filter { shadowConfig ->
            randoms.nextDouble() < shadowConfig.samplingProbability &&
                candidatesSize >= shadowConfig.batchSizeOfAtLeast
        }.toSet()

        for (pipeline in pipelinesToInference) {
            inferencePublishingExecutor.submit {
                val rankingProductTokenToDetails = context.getCandidates()
                    .sortedWith(MemoizedComparator.createAscending { randoms.nextInt(context.getCandidates().size) })
                    .take(pipeline.batchSizeOfAtLeast)
                    .associate { it.token to TestInferencePipelineJob.RankingProductDetails(it.retrievalSourceRank) }

                val sessionData = context.getFeaturesContext().rankingSessionData
                tryPublish {
                    TestInferencePipelineJob(
                        requestId = requestId,
                        brandTokens = listOf(),
                        rankingProductTokenToDetails = rankingProductTokenToDetails,
                        sourceName = contextSource,
                        pipelineName = pipeline.pipelineName,
                        sessionLevelData = TestInferencePipelineJob.SessionLevelData(
                            country = sessionData.country,
                            lastQuery = context.getUserInteractionFeaturesContext().queryProcessResults?.rawQueryText,
                            query = context.getFeaturesContext().queryProcessResults?.getNormalizedQueryText(),
                            retailerToken = sessionData.retailerToken?.id,
                            retailerStoreType = sessionData.retailerStyleQuizStoreType,
                            retailerContinent = Continent.getContinentFromCountry(sessionData.country),
                            retailerState = sessionData.bestAddress?.state,
                            offlineId = sessionData.offlineId?.offlineId,
                            queryRealTimeDCRFV0Embedding = context.getFeaturesContext()
                                .queryProcessResults
                                ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_DCRF_V0_EMBEDDING)
                                ?.get(),
                            queryRealTimeMLRV4Embedding = context.getFeaturesContext()
                                .queryProcessResults
                                ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_DEEP_TEXT_MLR_V4_EMBEDDING)
                                ?.get(),
                            queryRealTimeMLRV5Embedding = context.getFeaturesContext()
                                .queryProcessResults
                                ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_DEEP_TEXT_MLR_V5_EMBEDDING)
                                ?.get(),
                            queryRealTimeMLRV3Embedding = context.getFeaturesContext()
                                .queryProcessResults
                                ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_DEEP_TEXT_MLR_V3_1_EMBEDDING)
                                ?.get(),
                            queryRealTimeQRPV1Embedding = context.getFeaturesContext()
                                .queryProcessResults
                                ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_QRP_V1_EMBEDDING)
                                ?.get(),
                            queryRealTimeVisionV1Embedding = context.getFeaturesContext()
                                .queryProcessResults
                                ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_DEEP_TEXT_VISION_V1_EMBEDDING)
                                ?.get(),
                            retailerBoardProductSet = sessionData.retailerBoardProductSet,
                            retailerCartProductSet = sessionData.retailerCartProductSet,
                            retailerInCartProductSet = sessionData.retailerInCartProductSet,
                            retailerOrderProductSet = sessionData.retailerOrderProductSet,
                            retailerVisitProductSet = sessionData.retailerVisitProductSet,
                            userVisitId = sessionDataProvider.get()?.visitId,
                            userInteractionLog = context.getUserInteractionFeaturesContext().userInteractionLog,
                            retailerClosestFaireStoreType = sessionData.retailerClosestFaireStoreType,
                            retailerCuratedStoreType = sessionData.retailerCuratedStoreType,
                            lastNuxQuery = context.getNUXFeaturesContext()?.queryProcessResults?.getNormalizedQueryText(),
                            lastNuxProduct = context.getNUXFeaturesContext()?.currentProduct,
                            retailerTop10FdBrands = sessionData.retailerTop10FdBrands,
                            rankingCategoryPathIdentifier = context.getFeaturesContext().category?.pathIdentifier
                                ?: context.getUserInteractionFeaturesContext().category?.pathIdentifier
                                ?: context.getNUXFeaturesContext()?.category?.pathIdentifier,
                            currentProduct = (context.getFeaturesContext() as? CurrentProductContext)?.currentProduct,
                            entryPointBrandPathIdentifiers = sessionData.retailerEntryPointBrandPathIdentifiers,
                            entryPointProductPathIdentifiers = sessionData.retailerEntryPointProductPathIdentifiers,
                            entryPointBrandToken = sessionData.retailerEntryPointBrand,
                            entryPointProductToken = sessionData.retailerEntryPointProduct,
                            entryPointQuery = sessionData.retailerEntryPointQuery,
                            retailerTop10FdBrandsPathIdentifiers = sessionData.retailerTop10FdBrandsPathIdentifiers,
                            ipAddress = actionScopedRequestInformation.getIfInScope()?.ipAddress,
                            bestAddress = sessionData.bestAddress,
                            currentBrand = (context.getFeaturesContext() as? CurrentBrandContext)?.currentBrand,
                        ),
                    )
                }
            }
        }
    }

    /**
     * Publishes shadow jobs for brand recommenders that rank through
     * [com.faire.recommendations.recommenders.brand.ranker_applier.InferenceBrandRankerApplier], keyed by
     * [sourceName]. Session-less callers such as emails and background jobs resolve the setting's default segment.
     */
    fun maybePublishJob(
        requestId: String,
        sourceName: String,
        retailer: RecommenderRetailer,
        brandTokens: List<Token<BRAND>>,
        sourceBrandToken: Token<BRAND>?,
    ) {
        if (requestId.isEmpty() || brandTokens.isEmpty()) {
            return
        }

        val sessionData = sessionDataProvider.get()
        val shadowConfigs = try {
            val configsBySource = if (sessionData != null) {
                settings.get(sessionData, LAYOUT_INFERENCE_SERVICE_SHADOW_MODELS)
            } else {
                settings.get(ExperimentId.NONE, LAYOUT_INFERENCE_SERVICE_SHADOW_MODELS)
            }
            configsBySource.getOrElse(sourceName) { listOf() }
        } catch (e: Exception) {
            logger.warn(
                e,
                "InferenceService Shadow Test - cannot get shadow config setting. " +
                    "Skipping publishing job for context source: $sourceName",
            )
            return
        }

        val pipelinesToInference = shadowConfigs.filter { shadowConfig ->
            randoms.nextDouble() < shadowConfig.samplingProbability &&
                brandTokens.size >= shadowConfig.batchSizeOfAtLeast
        }.toSet()
        if (pipelinesToInference.isEmpty()) {
            return
        }

        val userVisitId = sessionData?.visitId
        val ipAddress = actionScopedRequestInformation.getIfInScope()?.ipAddress

        inferencePublishingExecutor.submit {
            val rankingSession: RankingSessionData
            val currentBrand: RankingBrand?
            val userInteractionLog: UserInteractionLog
            val lastNuxQuery: String?
            try {
                rankingSession = rankingSessionDataFetcher.get(
                    RankingSessionDataRetailer.fromRecommenderRetailer(retailer),
                )
                currentBrand = sourceBrandToken?.let {
                    RankingBrand.fromLayoutBrand(layoutEntitiesProvider.getLayoutBrand(it))
                }
                userInteractionLog = userVisitId?.let { userInteractionLogger.getUserInteractions(it) }
                    ?: UserInteractionLog()
                lastNuxQuery = userInteractionLog.getLatestProductSearchInteraction()?.query
                    ?.let { QueryProcessResults.createSimpleQueryProcessResults(it).getNormalizedRequestQueryText() }
            } catch (e: Exception) {
                logger.warn(
                    e,
                    "InferenceService Shadow Test - cannot build session data. " +
                        "Skipping publishing job for context source: $sourceName",
                )
                return@submit
            }

            for (pipeline in pipelinesToInference) {
                tryPublish {
                    TestInferencePipelineJob(
                        requestId = requestId,
                        rankingProductTokenToDetails = mapOf(),
                        brandTokens = brandTokens
                            .sortedWith(MemoizedComparator.createAscending { randoms.nextInt(brandTokens.size) })
                            .take(pipeline.batchSizeOfAtLeast),
                        sourceName = sourceName,
                        pipelineName = pipeline.pipelineName,
                        sessionLevelData = TestInferencePipelineJob.SessionLevelData(
                            country = rankingSession.country,
                            lastQuery = null,
                            query = null,
                            retailerToken = rankingSession.retailerToken?.id,
                            retailerStoreType = rankingSession.retailerStyleQuizStoreType,
                            retailerContinent = Continent.getContinentFromCountry(rankingSession.country),
                            retailerState = rankingSession.bestAddress?.state,
                            offlineId = rankingSession.offlineId?.offlineId,
                            queryRealTimeDCRFV0Embedding = null,
                            queryRealTimeMLRV4Embedding = null,
                            queryRealTimeMLRV5Embedding = null,
                            queryRealTimeMLRV3Embedding = null,
                            queryRealTimeQRPV1Embedding = null,
                            queryRealTimeVisionV1Embedding = null,
                            retailerBoardProductSet = rankingSession.retailerBoardProductSet,
                            retailerCartProductSet = rankingSession.retailerCartProductSet,
                            retailerInCartProductSet = rankingSession.retailerInCartProductSet,
                            retailerOrderProductSet = rankingSession.retailerOrderProductSet,
                            retailerVisitProductSet = rankingSession.retailerVisitProductSet,
                            userVisitId = userVisitId,
                            userInteractionLog = userInteractionLog,
                            retailerClosestFaireStoreType = rankingSession.retailerClosestFaireStoreType,
                            retailerCuratedStoreType = rankingSession.retailerCuratedStoreType,
                            lastNuxQuery = lastNuxQuery,
                            lastNuxProduct = null,
                            retailerTop10FdBrands = rankingSession.retailerTop10FdBrands,
                            rankingCategoryPathIdentifier = null,
                            currentProduct = null,
                            entryPointBrandPathIdentifiers = rankingSession.retailerEntryPointBrandPathIdentifiers,
                            entryPointProductPathIdentifiers = rankingSession.retailerEntryPointProductPathIdentifiers,
                            entryPointBrandToken = rankingSession.retailerEntryPointBrand,
                            entryPointProductToken = rankingSession.retailerEntryPointProduct,
                            entryPointQuery = rankingSession.retailerEntryPointQuery,
                            retailerTop10FdBrandsPathIdentifiers = rankingSession.retailerTop10FdBrandsPathIdentifiers,
                            ipAddress = ipAddress,
                            bestAddress = rankingSession.bestAddress,
                            currentBrand = currentBrand,
                        ),
                    )
                }
            }
        }
    }

    private fun tryPublish(jobCreator: () -> MqJob) {
        try {
            jobPublisher.publish(jobCreator())
        } catch (e: Throwable) {
            logger.error(e, "Problem publishing job to call Inference")
        }
    }
}
