package com.faire.layout.pipeline

import com.faire.address.Country
import com.faire.common.Randoms
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.InferenceServiceShadowModelConfig
import com.faire.layout.LayoutSetting.LAYOUT_INFERENCE_SERVICE_SHADOW_MODELS
import com.faire.ranking.RankingSessionData
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.activity.UserInteractionLog
import com.faire.recommendations.activity.UserInteractionLogger
import com.faire.search.ranking.RankingSessionDataFetcher
import com.faire.settings.ExperimentId
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.jupiter.api.Test
import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService

private const val SOURCE_NAME = "RealRetailerBrandInsightsFetcher"
private const val V1_PIPELINE = "ConsolidatedBrandRankerDeepLearningV1"
private const val REQUEST_ID = "request-id"
private const val BATCH_SIZE = 2
private val RETAILER_TOKEN = Token.generate<RETAILER>()
private val BRAND_TOKENS = List(3) { Token.generate<BRAND>() }

@TagProductArea(ProductArea.INFERENCE_SERVICE)
internal class PipelineTestJobPublisherBrandRankerApplierTest {
    private val publishedJobs = mutableListOf<MqJob>()
    private val jobPublisher = mockk<JobPublisher> {
        every { publish(any<MqJob>()) } answers { publishedJobs += firstArg<MqJob>() }
    }
    private val settings = mockk<Settings>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val randoms = mockk<Randoms> {
        every { nextDouble() } returns 0.5
        every { nextInt(any()) } returns 0
    }

    private val inlineExecutor = mockk<ExecutorService> {
        every { submit(any<Runnable>()) } answers {
            firstArg<Runnable>().run()
            CompletableFuture.completedFuture(null)
        }
        every { submit(any<Callable<Any?>>()) } answers {
            CompletableFuture.completedFuture(firstArg<Callable<Any?>>().call())
        }
    }

    private val publisher = createPublisher(
        rankingSessionDataFetcher = mockk {
            every { this@mockk.get(any()) } returns rankingSessionData()
        },
    )

    private val retailer = RecommenderRetailer(
        token = RETAILER_TOKEN,
        name = "Retailer",
        identityConfirmed = true,
        country = Country.USA,
        lastOrderAt = null,
        activeCartToken = null,
        bestAddress = null,
        isOnlineOnly = false,
        isSocialSeller = false,
        isReseller = false,
        stateForInsider = null,
        latestMembershipVersion = null,
        latestMembershipState = null,
        latestMembershipFreeShippingAll = false,
        createdAt = null,
        isFaireEmployeeRetailer = false,
    )

    @Test
    fun `publishes nothing when the source has no shadow entry`() {
        every { sessionDataProvider.get() } returns null
        every { settings.get(ExperimentId.NONE, LAYOUT_INFERENCE_SERVICE_SHADOW_MODELS) } returns mapOf()

        publish()

        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `publishes nothing when the sample misses`() {
        every { sessionDataProvider.get() } returns null
        every { settings.get(ExperimentId.NONE, LAYOUT_INFERENCE_SERVICE_SHADOW_MODELS) } returns
            shadowEntry(samplingProbability = 0.0)

        publish()

        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `publishes a v1 job for a session-less request from the default segment`() {
        every { sessionDataProvider.get() } returns null
        every { settings.get(ExperimentId.NONE, LAYOUT_INFERENCE_SERVICE_SHADOW_MODELS) } returns
            shadowEntry(samplingProbability = 1.0)

        val job = publishAndCapture()

        assertThat(job.requestId).isEqualTo(REQUEST_ID)
        assertThat(job.sourceName).isEqualTo(SOURCE_NAME)
        assertThat(job.pipelineName).isEqualTo(V1_PIPELINE)
        assertThat(job.brandTokens).hasSize(BATCH_SIZE).isSubsetOf(BRAND_TOKENS)
        assertThat(job.sessionLevelData?.retailerToken).isEqualTo(RETAILER_TOKEN.id)
        assertThat(job.sessionLevelData?.userVisitId).isNull()
        assertThat(job.sessionLevelData?.currentBrand).isNull()
    }

    @Test
    fun `publishes a v1 job for a request with a session`() {
        val sessionData = mockk<SessionData> { every { visitId } returns "visit-id" }
        every { sessionDataProvider.get() } returns sessionData
        every { settings.get(sessionData, LAYOUT_INFERENCE_SERVICE_SHADOW_MODELS) } returns
            shadowEntry(samplingProbability = 1.0)

        val job = publishAndCapture()

        assertThat(job.pipelineName).isEqualTo(V1_PIPELINE)
        assertThat(job.sessionLevelData?.userVisitId).isEqualTo("visit-id")
    }

    @Test
    fun `publishes nothing when there are fewer candidates than the batch size`() {
        every { sessionDataProvider.get() } returns null
        every { settings.get(ExperimentId.NONE, LAYOUT_INFERENCE_SERVICE_SHADOW_MODELS) } returns
            shadowEntry(samplingProbability = 1.0)

        publish(brandTokens = BRAND_TOKENS.take(BATCH_SIZE - 1))

        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `swallows a session data lookup failure inside the publishing task`() {
        every { sessionDataProvider.get() } returns null
        every { settings.get(ExperimentId.NONE, LAYOUT_INFERENCE_SERVICE_SHADOW_MODELS) } returns
            shadowEntry(samplingProbability = 1.0)
        val failingPublisher = createPublisher(
            rankingSessionDataFetcher = mockk {
                every { this@mockk.get(any()) } throws IllegalStateException("lookup failed")
            },
        )

        assertThatCode {
            failingPublisher.maybePublishJob(
                requestId = REQUEST_ID,
                sourceName = SOURCE_NAME,
                retailer = retailer,
                brandTokens = BRAND_TOKENS,
                sourceBrandToken = null,
            )
        }.doesNotThrowAnyException()
        assertThat(publishedJobs).isEmpty()
    }

    private fun createPublisher(rankingSessionDataFetcher: RankingSessionDataFetcher): PipelineTestJobPublisher {
        return PipelineTestJobPublisher(
            faireExecutors = mockk {
                every { newDirectExecutorService(any()) } returns inlineExecutor
            },
            env = mockk { every { isTest } returns true },
            jobPublisher = jobPublisher,
            randoms = randoms,
            sessionDataProvider = sessionDataProvider,
            actionScopedRequestInformation = mockk { every { getIfInScope() } returns null },
            streamingFeatureStore = mockk(),
            settings = settings,
            configVars = mockk(),
            rankingSessionDataFetcher = rankingSessionDataFetcher,
            userInteractionLogger = mockk<UserInteractionLogger> {
                every { getUserInteractions(any()) } returns UserInteractionLog()
            },
            layoutEntitiesProvider = mockk(),
        )
    }

    private fun publishAndCapture(): TestInferencePipelineJob {
        publish()
        return publishedJobs.single() as TestInferencePipelineJob
    }

    private fun publish(brandTokens: List<Token<BRAND>> = BRAND_TOKENS) {
        publisher.maybePublishJob(
            requestId = REQUEST_ID,
            sourceName = SOURCE_NAME,
            retailer = retailer,
            brandTokens = brandTokens,
            sourceBrandToken = null,
        )
    }

    private fun shadowEntry(samplingProbability: Double): Map<String, List<InferenceServiceShadowModelConfig>> {
        return mapOf(
            SOURCE_NAME to listOf(
                InferenceServiceShadowModelConfig(
                    pipelineName = V1_PIPELINE,
                    samplingProbability = samplingProbability,
                    batchSizeOfAtLeast = BATCH_SIZE,
                ),
            ),
        )
    }

    private fun rankingSessionData(): RankingSessionData {
        return RankingSessionData(
            retailerToken = RETAILER_TOKEN,
            country = Country.USA,
            bestAddress = null,
            stateForInsider = null,
            latestMembershipVersion = null,
            latestMembershipState = null,
            latestMembershipFreeShippingAll = false,
            retailerStyleQuizStoreType = null,
            offlineId = null,
            retailerTop10FdBrands = listOf(),
            retailerCuratedStoreType = null,
            retailerClosestFaireStoreType = null,
            retailerEntryPointQuery = null,
            retailerEntryPointProduct = null,
            retailerEntryPointBrand = null,
            retailerVisitProductSet = setOf(),
            retailerBoardProductSet = setOf(),
            retailerCartProductSet = setOf(),
            retailerInCartProductSet = setOf(),
            retailerOrderProductSet = setOf(),
            retailerEntryPointProductPathIdentifiers = listOf(),
            retailerEntryPointBrandPathIdentifiers = listOf(),
            retailerTop10FdBrandsPathIdentifiers = listOf(),
        )
    }
}
