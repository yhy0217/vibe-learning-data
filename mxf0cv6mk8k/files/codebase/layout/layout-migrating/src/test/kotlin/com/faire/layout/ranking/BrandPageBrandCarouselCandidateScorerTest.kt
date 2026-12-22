package com.faire.layout.ranking

import com.faire.address.Country
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.env.FakeEnv
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.machine_learning.ModelSettings
import com.faire.core.machine_learning.xgboost.XGBoostModelProvider
import com.faire.core.time.TestClock
import com.faire.proto.data.Brand
import com.faire.ranking.RankingBrand
import com.faire.ranking.RankingSessionData
import com.faire.recommendations.activity.UserInteractionLog
import com.faire.search.ranking.model.candidatescore.CandidateScoreAssert.Companion.assertThatCandidateScore
import com.faire.search.ranking.systems.brandbased.brandpagebrandcarousel.BrandPageBrandCarouselRankingContext
import com.faire.search.ranking.systems.brandbased.brandpagebrandcarousel.features.BrandPageBrandCarouselFeaturesContext
import com.faire.search.ranking.systems.brandbased.brandpagebrandcarousel.features.BrandPageBrandCarouselUserInteractionFeaturesContext
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val RETAILER_TOKEN = "r_1".toToken<RETAILER>()

@TagProductArea(ProductArea.AWS_SAGEMAKER)
internal class BrandPageBrandCarouselCandidateScorerTest {
    private val brand = RankingBrand.create(
        token = "b_brand".toToken(),
        name = "Brand",
        score = null,
        primaryCategory = Brand.PrimaryCategory.PETS,
        createdAt = null,
        firstActiveAt = null,
        numberOfStockists = null,
        basedInCountry = null,
        basedInState = null,
        minimums = listOf(),
        forbidsSocialMediaOnlyRetailers = false,
        forbidsBusinessUseBuyers = false,
        forbidsOnlineOnlyRetailers = false,
        restrictedGeoConstraints = listOf(),
        forbiddenStates = listOf(),
    )

    @BeforeEach
    fun setUp() {
        TestErrorAppender.reset()
        val logWatchers = setOf(
            TestErrorAppender.getFactory(),
        )
        Logger.setInstances(FakeEnv(), TestClock(), null, logWatchers, null)
    }

    @Test
    fun `BrandPageBrandCarouselCandidateScorer returns score even when it has no models`() {
        val brandScorer = BrandPageBrandCarouselCandidateScorer(
            model = null,
            scoringBatchSize = 100,
        )
        val score = brandScorer.scoreCandidate(brand)

        assertThatCandidateScore(score.getTypedScore()).hasKnownValue(0.0)
        assertThat(TestErrorAppender.removeMessagesContaining("Model for similar brand ranker is null")).isTrue()
    }

    @Test
    fun `Brand page BYML inference model uses consolidated brand ranker dl v0`() {
        val v0Model = mockk<LayoutInferenceCandidateScoringModel<RankingBrand>>()

        val model = createScorer(isDlV1Enabled = false, v0Model = v0Model, v1Model = mockk())

        assertThat(model.getSubModels()).containsExactly(v0Model)
    }

    @Test
    fun `Brand page BYML inference model uses consolidated brand ranker dl v1 in treatment`() {
        val v1Model = mockk<LayoutInferenceCandidateScoringModel<RankingBrand>>()

        val model = createScorer(isDlV1Enabled = true, v0Model = mockk(), v1Model = v1Model)

        assertThat(model.getSubModels()).containsExactly(v1Model)
    }

    private fun createScorer(
        isDlV1Enabled: Boolean,
        v0Model: LayoutInferenceCandidateScoringModel<RankingBrand>,
        v1Model: LayoutInferenceCandidateScoringModel<RankingBrand>,
    ): BrandPageBrandCarouselCandidateScorer {
        val settings = mockk<Settings>()
        every { settings.get(ModelSettings.RANKING_PDP_CAROUSELS_SAGEMAKER_BATCH_SIZE) } returns 100
        val featuresContext = BrandPageBrandCarouselFeaturesContext(
            brands = listOf(),
            currentBrand = brand,
            rankingSessionData = loggedInRankingSessionData(),
        )
        val context = BrandPageBrandCarouselRankingContext(
            sourceName = "Source",
            featuresContext = featuresContext,
            userInteractionFeaturesContext = BrandPageBrandCarouselUserInteractionFeaturesContext(
                brandPageBrandCarouselFeaturesContext = featuresContext,
                userInteractionLog = UserInteractionLog(),
            ),
            requestId = "request_1",
        )
        val v0Factory = mockk<LayoutInferenceConsolidatedBrandRankerDeepLearningV0ScoringModel.Factory> {
            every {
                create(
                    context = context,
                    promotedType = "ORGANIC",
                    isLoggedInMetricLabel = true,
                    surfaceMetricLabel = "BrandPageCarousel",
                )
            } returns v0Model
        }
        val v1Factory = mockk<LayoutInferenceConsolidatedBrandRankerDeepLearningV1ScoringModel.Factory> {
            every {
                create(
                    context = context,
                    promotedType = "ORGANIC",
                    isLoggedInMetricLabel = true,
                    surfaceMetricLabel = "BrandPageCarousel",
                )
            } returns v1Model
        }
        val candidateScoringModelFactory = BrandPageBrandCarouselCandidateScorerFactory(
            settings = settings,
            xgBoostModelProvider = mockk<XGBoostModelProvider>(),
            consolidatedBrandRankerDlV1AssignmentResolver = mockk<ConsolidatedBrandRankerDlV1AssignmentResolver> {
                every { isEnabled(RETAILER_TOKEN) } returns isDlV1Enabled
            },
            inferenceConsolidatedBrandRankerDeepLearningV0ScoringModelFactory = v0Factory,
            inferenceConsolidatedBrandRankerDeepLearningV1ScoringModelFactory = v1Factory,
        )

        return candidateScoringModelFactory.createFromContext(context) as BrandPageBrandCarouselCandidateScorer
    }

    private fun loggedInRankingSessionData(): RankingSessionData {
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
