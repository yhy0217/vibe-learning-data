package com.faire.layout.recommendations.brand.ranker_applier

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.test.ResettableFake
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestSessionDataProvider
import com.faire.inference.generated.callers.ConsolidatedBrandRankerDeepLearningV0Caller
import com.faire.inference.generated.callers.ConsolidatedBrandRankerDeepLearningV1Caller
import com.faire.layout.LayoutComponentTestModule
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.pipeline.PipelineTestJobPublisher
import com.faire.layout.ranking.RecommendationConsolidatedV01BrandRankerContext
import com.faire.ranking.Ranker
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.recommenders.brand.ranker_applier.InferenceBrandRankerApplier
import com.faire.search.settings.SearchRecommendationSettings.CONSOLIDATED_BRAND_RANKER_DL_V1_261103
import com.faire.settings.SettingsMutator
import com.google.inject.Provides
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val CANDIDATE_TOKENS = List(2) { Token.generate<BRAND>() }
private val V0_RANKING = listOf(CANDIDATE_TOKENS[1])
private val V1_RANKING = listOf(CANDIDATE_TOKENS[0])
private const val SOURCE_NAME = "test"

private data class ShadowPublish(val sourceName: String, val brandTokens: List<Token<BRAND>>)

@Singleton
private class ShadowPublishRecorder @Inject constructor() : ResettableFake {
    val publishes = mutableListOf<ShadowPublish>()

    override fun reset() {
        publishes.clear()
    }
}

private fun createV0RankerFactory(): Ranker.Factory<
    RecommendationConsolidatedV01BrandRankerContext,
    ConsolidatedBrandRankerDeepLearningV0Caller,
    Token<BRAND>,
    RecommenderRetailer,
    > {
    return mockk {
        every {
            create(caller = ConsolidatedBrandRankerDeepLearningV0Caller, audience = any(), context = any())
        } returns mockk {
            every { batchRank(CANDIDATE_TOKENS) } returns V0_RANKING
        }
    }
}

private fun createV1RankerFactory(): Ranker.Factory<
    RecommendationConsolidatedV01BrandRankerContext,
    ConsolidatedBrandRankerDeepLearningV1Caller,
    Token<BRAND>,
    RecommenderRetailer,
    > {
    return mockk {
        every {
            create(caller = ConsolidatedBrandRankerDeepLearningV1Caller, audience = any(), context = any())
        } returns mockk {
            every { batchRank(CANDIDATE_TOKENS) } returns V1_RANKING
        }
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PAGE_RECOMMENDATIONS)
internal class LayoutInferenceBrandRankerApplierDlV1AssignmentTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(LayoutComponentTestModule(installSettingsModules = true))
            bind<LayoutEntitiesProvider>().toInstance(mockk())
            bindTypeLiteral<
                Ranker.Factory<
                    RecommendationConsolidatedV01BrandRankerContext,
                    ConsolidatedBrandRankerDeepLearningV0Caller,
                    Token<BRAND>,
                    RecommenderRetailer,
                    >,
                >().toInstance(createV0RankerFactory())
            bindTypeLiteral<
                Ranker.Factory<
                    RecommendationConsolidatedV01BrandRankerContext,
                    ConsolidatedBrandRankerDeepLearningV1Caller,
                    Token<BRAND>,
                    RecommenderRetailer,
                    >,
                >().toInstance(createV1RankerFactory())
        }

        @Provides
        @Singleton
        fun providePipelineTestJobPublisher(recorder: ShadowPublishRecorder): PipelineTestJobPublisher {
            return mockk {
                every {
                    maybePublishJob(
                        requestId = any(),
                        sourceName = any(),
                        retailer = any(),
                        brandTokens = any(),
                        sourceBrandToken = any(),
                    )
                } answers {
                    recorder.publishes += ShadowPublish(sourceName = secondArg(), brandTokens = arg(3))
                }
            }
        }
    }

    @Inject
    private lateinit var factory: LayoutInferenceBrandRankerApplier.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var shadowPublishRecorder: ShadowPublishRecorder

    private val recommenderRetailer = RecommenderRetailer(
        token = Token.generate<RETAILER>(),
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

    @BeforeEach
    fun setUp() {
        sessionDataProvider.remove()
    }

    @Test
    fun `rank uses the consolidated brand ranker dl v0 for retailers in control`() {
        settingsMutator.writeSingleValue(CONSOLIDATED_BRAND_RANKER_DL_V1_261103, false)

        assertThat(rank()).isEqualTo(V0_RANKING)
    }

    @Test
    fun `rank uses the consolidated brand ranker dl v1 for session-less retailers in treatment`() {
        settingsMutator.writeSingleValue(CONSOLIDATED_BRAND_RANKER_DL_V1_261103, true)

        assertThat(rank()).isEqualTo(V1_RANKING)
    }

    @Test
    fun `rank skips both rankers when there are no candidates`() {
        settingsMutator.writeSingleValue(CONSOLIDATED_BRAND_RANKER_DL_V1_261103, true)

        assertThat(rank(candidates = listOf())).isEmpty()
        assertThat(shadowPublishRecorder.publishes).isEmpty()
    }

    @Test
    fun `rank offers the candidates to the shadow publisher under the caller source name`() {
        settingsMutator.writeSingleValue(CONSOLIDATED_BRAND_RANKER_DL_V1_261103, false)

        rank()

        assertThat(shadowPublishRecorder.publishes).containsExactly(
            ShadowPublish(sourceName = SOURCE_NAME, brandTokens = CANDIDATE_TOKENS),
        )
    }

    private fun rank(candidates: List<Token<BRAND>> = CANDIDATE_TOKENS): List<Token<BRAND>> {
        return factory.create(
            audience = recommenderRetailer,
            data = InferenceBrandRankerApplier.InferenceBrandRankerApplierData(
                requestId = "test-request",
                maxBrandsToTake = 10,
            ),
        ).rank(
            rawEntities = candidates,
            sourceName = SOURCE_NAME,
        )
    }
}
