package com.faire.layout.ranking.systems.productbased.morefrombrand.model

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.machine_learning.ModelSettings
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.ranking.LayoutInferenceCandidateScoringModel
import com.faire.layout.ranking.LayoutInferenceConsolidatedRankerDLV1ScoringModel
import com.faire.layout.ranking.LayoutInferenceConsolidatedRankerDLV2ScoringModel
import com.faire.layout.ranking.LayoutInferenceConsolidatedRankerV2ScoringModel
import com.faire.layout.ranking.systems.productbased.morefrombrand.MoreFromBrandRankingContext
import com.faire.layout.ranking.systems.productbased.morefrombrand.features.MoreFromBrandFeaturesContext
import com.faire.layout.ranking.systems.productbased.morefrombrand.features.MoreFromBrandUserInteractionFeaturesContext
import com.faire.proto.data.Product
import com.faire.ranking.RankingProduct
import com.faire.search.ranking.model.candidatescore.CandidateScore
import com.faire.search.ranking.model.candidatescore.ModelCandidateScore
import com.faire.search.scores.DownrankScore
import com.faire.search.settings.CoreSearchQueryUnderstandingAndRetrievalSetting.VISION_V2_1_IN_FBT_260702
import com.faire.search.settings.CoreSearchQueryUnderstandingAndRetrievalSetting.VISION_V2_1_IN_PDP_260330
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH_QUERY_UNDERSTANDING_AND_RETRIEVAL)
internal class RealMoreFromBrandCandidateScorerFactoryTest {
    private val mockConsolidatedV2Factory = mockk<LayoutInferenceConsolidatedRankerV2ScoringModel.Factory>()
    private val mockConsolidatedDLV1Factory = mockk<LayoutInferenceConsolidatedRankerDLV1ScoringModel.Factory>()
    private val mockConsolidatedDLV2Factory = mockk<LayoutInferenceConsolidatedRankerDLV2ScoringModel.Factory>()
    private val mockVisionV21Factory = mockk<LayoutInferenceVisionV21ScoringModel.Factory>()
    private val mockSessionDataProvider = mockk<SessionDataProvider>()
    private val mockSettings = mockk<Settings>(relaxed = true)
    private val mockContext = mockk<MoreFromBrandRankingContext>()
    private val mockSessionData = mockk<SessionData>()

    private val stubCvrModel = StubScoringModel("cvr_model", 0.5)
    private val stubDLV1Model = StubScoringModel("dl_v1_model", 0.7)
    private val stubDLV2Model = StubScoringModel("dl_v2_model", 0.9)

    @BeforeEach
    fun setup() {
        val retailerToken = "r_123".toToken<RETAILER>()
        every { mockSessionDataProvider.get() } returns mockSessionData
        every { mockSessionData.retailerToken } returns retailerToken
        every { mockContext.getSource() } returns "more_from_brand"
        every { mockSettings.get(ModelSettings.RANKING_PDP_CAROUSELS_SAGEMAKER_BATCH_SIZE) } returns 100
        every { mockSettings.getAndRecordAssignment(mockSessionData, ModelSettings.CONSOLIDATED_RANKER_DL_V2_261028) } returns false
        // Default the Vision XP to false so the factory's sessionData-only getAndRecordAssignment call
        // (which runs even when the retailerToken is null) has a concrete Boolean to return.
        every { mockSettings.getAndRecordAssignment(mockSessionData, VISION_V2_1_IN_PDP_260330) } returns false
        every { mockSettings.getAndRecordAssignment(mockSessionData, VISION_V2_1_IN_FBT_260702) } returns false
        every {
            mockSettings.getAndRecordAssignment(
                mockSessionData,
                ModelSettings.LOGGED_OUT_CONSOLIDATED_RANKER_DL_V2_261029,
            )
        } returns false
        every {
            mockConsolidatedV2Factory.create<MoreFromBrandFeaturesContext, MoreFromBrandUserInteractionFeaturesContext>(
                any(),
                any(),
                any(),
                any(),
            )
        } returns stubCvrModel
        every {
            mockConsolidatedDLV1Factory.create<MoreFromBrandFeaturesContext, MoreFromBrandUserInteractionFeaturesContext>(
                any(),
                any(),
                any(),
                any(),
            )
        } returns stubDLV1Model
        every {
            mockConsolidatedDLV2Factory.create<MoreFromBrandFeaturesContext, MoreFromBrandUserInteractionFeaturesContext>(
                any(),
                any(),
                any(),
                any(),
            )
        } returns stubDLV2Model
    }

    @Test
    fun `creates scorer with vision V2_1 when FBT experiment is enabled`() {
        every { mockSettings.getAndRecordAssignment(mockSessionData, VISION_V2_1_IN_PDP_260330) } returns false
        every { mockSettings.getAndRecordAssignment(mockSessionData, VISION_V2_1_IN_FBT_260702) } returns true
        every { mockVisionV21Factory.create(mockContext) } returns mockk<LayoutInferenceVisionV21ScoringModel>(relaxed = true)

        val factory = createFactory()
        val scorer = factory.createFromContext(mockContext)

        assertThat(scorer.getSubModels()).hasSize(2)
    }

    @Test
    fun `creates scorer with vision V2_1 when FBT experiment is enabled on collection carousel source`() {
        every { mockContext.getSource() } returns "more_from_brand.collection_carousel"
        every { mockSettings.getAndRecordAssignment(mockSessionData, VISION_V2_1_IN_PDP_260330) } returns false
        every { mockSettings.getAndRecordAssignment(mockSessionData, VISION_V2_1_IN_FBT_260702) } returns true
        every { mockVisionV21Factory.create(mockContext) } returns mockk<LayoutInferenceVisionV21ScoringModel>(relaxed = true)

        val factory = createFactory()
        val scorer = factory.createFromContext(mockContext)

        assertThat(scorer.getSubModels()).hasSize(2)
    }

    @Test
    fun `does not record FBT XP assignment when broad PDP experiment is enabled`() {
        every { mockSettings.getAndRecordAssignment(mockSessionData, VISION_V2_1_IN_PDP_260330) } returns true
        every { mockVisionV21Factory.create(mockContext) } returns mockk<LayoutInferenceVisionV21ScoringModel>(relaxed = true)

        val factory = createFactory()
        factory.createFromContext(mockContext)

        verify(exactly = 0) {
            mockSettings.getAndRecordAssignment(mockSessionData, VISION_V2_1_IN_FBT_260702)
        }
    }

    @Test
    fun `creates scorer with vision V2_1 when experiment is enabled`() {
        every { mockSettings.getAndRecordAssignment(mockSessionData, VISION_V2_1_IN_PDP_260330) } returns true
        every { mockVisionV21Factory.create(mockContext) } returns mockk<LayoutInferenceVisionV21ScoringModel>(relaxed = true)

        val factory = createFactory()
        val scorer = factory.createFromContext(mockContext)

        assertThat(scorer.getSubModels()).hasSize(2)
    }

    @Test
    fun `creates scorer without vision when experiment is disabled`() {
        every { mockSettings.getAndRecordAssignment(mockSessionData, VISION_V2_1_IN_PDP_260330) } returns false

        val factory = createFactory()
        val scorer = factory.createFromContext(mockContext)

        assertThat(scorer.getSubModels()).hasSize(1)
    }

    @Test
    fun `creates scorer without vision when session is null`() {
        every { mockSessionDataProvider.get() } returns null

        val factory = createFactory()
        val scorer = factory.createFromContext(mockContext)

        assertThat(scorer.getSubModels()).hasSize(1)
    }

    @Test
    fun `uses DLV1 model for logged-in retailer when V2 XP is disabled`() {
        every { mockSettings.getAndRecordAssignment(mockSessionData, VISION_V2_1_IN_PDP_260330) } returns false

        val factory = createFactory()
        val scorer = factory.createFromContext(mockContext)

        assertThat(scorer.getSubModels()).hasSize(1)
        assertThat(scorer.getSubModels().first().getName()).isEqualTo("dl_v1_model")
    }

    @Test
    fun `uses DLV2 model when V2 XP is enabled for logged-in retailer`() {
        every {
            mockSettings.getAndRecordAssignment(
                mockSessionData,
                ModelSettings.CONSOLIDATED_RANKER_DL_V2_261028,
            )
        } returns true
        every { mockSettings.getAndRecordAssignment(mockSessionData, VISION_V2_1_IN_PDP_260330) } returns false

        val factory = createFactory()
        val scorer = factory.createFromContext(mockContext)

        assertThat(scorer.getSubModels()).hasSize(1)
        assertThat(scorer.getSubModels().first().getName()).isEqualTo("dl_v2_model")
    }

    @Test
    fun `does not read logged-in V2 setting when session has no retailer token`() {
        every { mockSessionData.retailerToken } returns null
        every { mockSessionData.isLoggedOut } returns true
        every { mockSessionData.isRobot } returns false

        val factory = createFactory()
        factory.createFromContext(mockContext)

        verify(exactly = 0) {
            mockSettings.getAndRecordAssignment(
                mockSessionData,
                ModelSettings.CONSOLIDATED_RANKER_DL_V2_261028,
            )
        }
    }

    @Test
    fun `logged out users use DLV2 when logged out XP is enabled`() {
        every { mockSessionData.retailerToken } returns null
        every { mockSessionData.isLoggedOut } returns true
        every { mockSessionData.isRobot } returns false
        every {
            mockSettings.getAndRecordAssignment(
                mockSessionData,
                ModelSettings.LOGGED_OUT_CONSOLIDATED_RANKER_DL_V2_261029,
            )
        } returns true
        every { mockSettings.getAndRecordAssignment(mockSessionData, VISION_V2_1_IN_PDP_260330) } returns false

        val factory = createFactory()
        val scorer = factory.createFromContext(mockContext)

        assertThat(scorer.getSubModels()).hasSize(1)
        assertThat(scorer.getSubModels().first().getName()).isEqualTo("dl_v2_model")
    }

    @Test
    fun `logged out users use V2 when logged out XP is disabled`() {
        every { mockSessionData.retailerToken } returns null
        every { mockSessionData.isLoggedOut } returns true
        every { mockSessionData.isRobot } returns false
        every {
            mockSettings.getAndRecordAssignment(
                mockSessionData,
                ModelSettings.LOGGED_OUT_CONSOLIDATED_RANKER_DL_V2_261029,
            )
        } returns false
        every { mockSettings.getAndRecordAssignment(mockSessionData, VISION_V2_1_IN_PDP_260330) } returns false

        val factory = createFactory()
        val scorer = factory.createFromContext(mockContext)

        assertThat(scorer.getSubModels()).hasSize(1)
        assertThat(scorer.getSubModels().first().getName()).isEqualTo("cvr_model")
    }

    @Test
    fun `compound scoring with vision produces correct sub-model structure`() {
        val mockVisionModel = mockk<LayoutInferenceVisionV21ScoringModel>()
        every { mockVisionModel.getName() } returns LayoutInferenceVisionV21ScoringModel.VISION_V21_SCORER_NAME
        every { mockVisionModel.batchScoreCandidates(any()) } answers {
            val candidates = firstArg<List<RankingProduct>>()
            candidates.map {
                ModelCandidateScore(
                    CandidateScore.Score.Known(0.8),
                    LayoutInferenceVisionV21ScoringModel.VISION_V21_SCORER_NAME,
                )
            }
        }
        every { mockSettings.getAndRecordAssignment(mockSessionData, VISION_V2_1_IN_PDP_260330) } returns true
        every { mockVisionV21Factory.create(mockContext) } returns mockVisionModel

        val factory = createFactory()
        val scorer = factory.createFromContext(mockContext)
        val candidates = listOf(createRankingProduct("p_1"))
        val scores = scorer.batchScoreCandidates(candidates)

        assertThat(scores).hasSize(1)
        val score = scores.first()
        assertThat(score.getName()).isEqualTo("MORE_FROM_BRAND_FIRST_PASS")
        assertThat(score.getScore()).isEqualTo(0.7)
        assertThat(score.getSubModelScores()).hasSize(2)
        assertThat(score.getSubModelScores()[0].getName()).isEqualTo("dl_v1_model")
        assertThat(score.getSubModelScores()[0].getScore()).isEqualTo(0.7)
        assertThat(score.getSubModelScores()[1].getName()).isEqualTo(LayoutInferenceVisionV21ScoringModel.VISION_V21_SCORER_NAME)
        assertThat(score.getSubModelScores()[1].getScore()).isEqualTo(0.8)
    }

    private fun createFactory(): RealMoreFromBrandCandidateScorerFactory = RealMoreFromBrandCandidateScorerFactory(
        inferenceConsolidatedRankerV2ScoringModelFactory = mockConsolidatedV2Factory,
        inferenceConsolidatedRankerDLV1ScoringModelFactory = mockConsolidatedDLV1Factory,
        inferenceConsolidatedRankerDLV2ScoringModelFactory = mockConsolidatedDLV2Factory,
        inferenceVisionV21ScoringModelFactory = mockVisionV21Factory,
        sessionDataProvider = mockSessionDataProvider,
        settings = mockSettings,
    )

    private fun createRankingProduct(tokenId: String): RankingProduct {
        return RankingProduct(
            token = tokenId.toToken<PRODUCT>(),
            brandToken = "b_brand".toToken<BRAND>(),
            name = "Product",
            description = "",
            productState = Product.State.FOR_SALE,
            taxonomyTypeName = null,
            taxonomyTypeToken = null,
            newScore = 0L,
            downrankScoreV3 = DownrankScore(0L),
            downrankScoreEu = DownrankScore(0L),
            pricingDownrankScore = DownrankScore(0L),
            maxOptionWholesalePriceUsdCents = 10_00L,
            maxOptionRetailPriceUsdCents = null,
            firstPurchasableAt = null,
            createdAt = 0L,
            attributeValues = listOf(),
            searchableAttributeValues = listOf(),
            pricingDownrankPenalized = false,
            catalogVerificationRefusalDownrank = false,
            descriptionKeyWords = null,
            sellThroughRate = null,
            visionLabels = null,
            candidateIndex = -1,
            retrievalSourceRank = mapOf("retrievalSource" to -1),
            gtins = setOf(),
            isCounterfeit = false,
            isDuplicate = false,
        )
    }

    private class StubScoringModel(
        private val modelName: String,
        private val scoreValue: Double,
    ) : LayoutInferenceCandidateScoringModel<RankingProduct>() {
        override fun getName(): String = modelName

        override fun getFinalModelFeatures(enableDsl: Boolean): Set<String> = setOf()

        override fun scoreCandidates(candidates: List<RankingProduct>): List<ModelCandidateScore> =
            candidates.map { ModelCandidateScore(CandidateScore.Score.Known(scoreValue), modelName) }
    }
}
