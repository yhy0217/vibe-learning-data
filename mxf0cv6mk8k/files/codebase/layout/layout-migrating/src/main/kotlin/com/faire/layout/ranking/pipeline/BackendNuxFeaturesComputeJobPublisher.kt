package com.faire.layout.ranking.pipeline

import com.faire.core.env.Env
import com.faire.core.executors.FaireExecutors
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.proto.inference.offline_features.OfflineFloatArrayFeatureName
import com.faire.search.ranking.job.NuxFeaturesComputeJob
import com.faire.search.ranking.settings.CoreRankingSetting
import com.faire.search.ranking.systems.productbased.common.ProductRankingContext
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Publishes [NuxFeaturesComputeJob] asynchronously using an executor
 */
@Singleton
@TagProductArea(ProductArea.RANKING)
class BackendNuxFeaturesComputeJobPublisher @Inject internal constructor(
    faireExecutors: FaireExecutors,
    env: Env,
    private val jobPublisher: JobPublisher,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
) {
    private val jobPublishingExecutor = if (env.isTest) {
        faireExecutors.newDirectExecutorService(
            executorServiceName = "test-search-nux-features-compute-job-publisher-executor-service",
        )
    } else {
        faireExecutors.newFixedThreadPool(
            executorServiceName = "backend-nux-features-compute-job-publisher-executor-service",
            threadPoolSize = 16,
        )
    }

    fun maybePublishJob(context: ProductRankingContext<*, *>) {
        if (requestInformationProvider.getIfInScope()?.isPerfDarkReads == true) return

        val requestId = context.requestId
        val sessionData = sessionDataProvider.get()
        if (
            sessionData == null ||
            // No retailer means there is nothing for the downstream `LastNuxFeaturesLogAndWait` call to attribute
            // the streamed NUX features to, so skip publishing entirely for logged-out / non-retailer sessions.
            sessionData.retailerToken == null ||
            requestId.isNullOrEmpty() ||
            context.getCandidates().isEmpty()
        ) {
            return
        }

        jobPublishingExecutor.submit {
            val bathSize = settings.get(CoreRankingSetting.BACKEND_NUX_FEATURE_COMPUTE_JOB_CANDIDATE_BATCH_SIZE)
            val jobs = context.getCandidates().chunked(bathSize) { candidatesChunk ->
                NuxFeaturesComputeJob(
                    requestId = requestId,
                    source = context.getSource(),
                    rankingProductTokens = candidatesChunk.map { it.token },
                    lastNuxProduct = context.getNUXFeaturesContext()?.currentProduct,
                    lastNuxAtcProductToken = context.getNUXFeaturesContext()?.currentCartedProduct?.token,
                    lastNuxQuery = context.getNUXFeaturesContext()?.queryProcessResults?.getNormalizedQueryText(),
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
                    queryRealTimeVisionV21Embedding = context.getFeaturesContext()
                        .queryProcessResults
                        ?.embeddingFuture(OfflineFloatArrayFeatureName.QUERY_TEXT_VISION_V2_1_EMBEDDING)
                        ?.get(),
                    retailerToken = sessionData.retailerToken,
                    query = context.getFeaturesContext()
                        .queryProcessResults
                        ?.getNormalizedQueryText(),
                )
            }
            jobPublisher.publishInBatch(jobs)
        }
    }
}
