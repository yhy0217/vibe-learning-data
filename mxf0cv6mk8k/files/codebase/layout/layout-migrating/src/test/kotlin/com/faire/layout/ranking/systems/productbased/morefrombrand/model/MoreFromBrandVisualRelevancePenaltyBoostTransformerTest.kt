package com.faire.layout.ranking.systems.productbased.morefrombrand.model

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.ranking.systems.productbased.morefrombrand.MoreFromBrandRankingContext
import com.faire.proto.data.Product
import com.faire.proto.settings.VisionV2BlendingConfig
import com.faire.ranking.RankingProduct
import com.faire.search.ranking.model.CandidateSet
import com.faire.search.ranking.model.candidatescore.CandidateScore
import com.faire.search.ranking.model.candidatescore.CandidateScoreResponseBuilder
import com.faire.search.scores.DownrankScore
import com.faire.search.settings.CoreSearchQueryUnderstandingAndRetrievalSetting.VISION_V2_1_IN_FBT_260702
import com.faire.search.settings.CoreSearchQueryUnderstandingAndRetrievalSetting.VISION_V2_1_IN_PDP_260330
import com.faire.search.settings.CoreSearchQueryUnderstandingAndRetrievalSetting.VISION_V2_1_PDP_VALUE_MODEL_CONFIG
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.data.Offset
import org.junit.jupiter.api.Test
import kotlin.math.exp
import kotlin.math.ln

@TagProductArea(ProductArea.SEARCH_QUERY_UNDERSTANDING_AND_RETRIEVAL)
internal class MoreFromBrandVisualRelevancePenaltyBoostTransformerTest {
    @Test
    fun `transform applies logit-space blending formula correctly`() {
        val config = VisionV2BlendingConfig(
            coefficients = mapOf(
                "INTERCEPT" to 0.0,
                "RANKER_BETA" to 0.5,
                "VISION_BETA" to 0.5,
            ),
        )
        val transformer = MoreFromBrandVisualRelevancePenaltyBoostTransformer(config)

        val candidate1 = createRankingProduct("p_1")
        val candidate2 = createRankingProduct("p_2")

        val visionScore1 = mockCandidateScore(
            0.8,
            LayoutInferenceVisionV21ScoringModel.VISION_V21_SCORER_NAME,
        )
        val visionScore2 = mockCandidateScore(
            0.5,
            LayoutInferenceVisionV21ScoringModel.VISION_V21_SCORER_NAME,
        )

        val rankerScore1 = 0.4
        val rankerScore2 = 0.7

        val originalScore1 = mockCandidateScore(rankerScore1, "MainModel", listOf(visionScore1))
        val originalScore2 = mockCandidateScore(rankerScore2, "MainModel", listOf(visionScore2))

        val candidateSet = CandidateSet(
            mapOf(
                candidate1 to originalScore1,
                candidate2 to originalScore2,
            ),
        )

        val transformed = transformer.transform(candidateSet)

        val logit1 = probabilityToLogit(rankerScore1)
        val expected1 = logistic(0.0 + 0.5 * logit1 + 0.5 * 0.8)
        assertThat(transformed[candidate1]?.getScore()).isCloseTo(expected1, Offset.offset(1e-6))

        val logit2 = probabilityToLogit(rankerScore2)
        val expected2 = logistic(0.0 + 0.5 * logit2 + 0.5 * 0.5)
        assertThat(transformed[candidate2]?.getScore()).isCloseTo(expected2, Offset.offset(1e-6))
    }

    @Test
    fun `transform returns original candidateSet when vision score is missing`() {
        val config = VisionV2BlendingConfig(
            coefficients = mapOf(
                "INTERCEPT" to 0.0,
                "RANKER_BETA" to 1.0,
                "VISION_BETA" to 0.0,
            ),
        )
        val transformer = MoreFromBrandVisualRelevancePenaltyBoostTransformer(config)

        val candidate1 = createRankingProduct("p_1")
        val originalScore1 = mockCandidateScore(0.5, "MainModel", listOf())

        val candidateSet = CandidateSet(
            mapOf(candidate1 to originalScore1),
        )

        val transformed = transformer.transform(candidateSet)

        assertThat(transformed[candidate1]).isSameAs(originalScore1)
    }

    @Test
    fun `transform with default config preserves original score`() {
        val config = VisionV2BlendingConfig(
            coefficients = mapOf(
                "INTERCEPT" to 0.0,
                "RANKER_BETA" to 1.0,
                "VISION_BETA" to 0.0,
            ),
        )
        val transformer = MoreFromBrandVisualRelevancePenaltyBoostTransformer(config)

        val candidate1 = createRankingProduct("p_1")
        val visionScore1 = mockCandidateScore(
            0.8,
            LayoutInferenceVisionV21ScoringModel.VISION_V21_SCORER_NAME,
        )
        val originalScore1 = mockCandidateScore(0.4, "MainModel", listOf(visionScore1))

        val candidateSet = CandidateSet(mapOf(candidate1 to originalScore1))

        val transformed = transformer.transform(candidateSet)

        val logit = probabilityToLogit(0.4)
        val expected = logistic(0.0 + 1.0 * logit + 0.0 * 0.8)
        assertThat(transformed[candidate1]?.getScore()).isCloseTo(expected, Offset.offset(1e-6))
        assertThat(expected).isCloseTo(0.4, Offset.offset(1e-6))
    }

    @Test
    fun `transform handles visionBeta only correctly`() {
        val config = VisionV2BlendingConfig(
            coefficients = mapOf(
                "INTERCEPT" to 0.0,
                "RANKER_BETA" to 0.0,
                "VISION_BETA" to 1.0,
            ),
        )
        val transformer = MoreFromBrandVisualRelevancePenaltyBoostTransformer(config)

        val candidate1 = createRankingProduct("p_1")
        val visionScore1 = mockCandidateScore(
            0.8,
            LayoutInferenceVisionV21ScoringModel.VISION_V21_SCORER_NAME,
        )
        val originalScore1 = mockCandidateScore(0.4, "MainModel", listOf(visionScore1))

        val candidateSet = CandidateSet(mapOf(candidate1 to originalScore1))

        val transformed = transformer.transform(candidateSet)

        val expected = logistic(0.0 + 0.0 * probabilityToLogit(0.4) + 1.0 * 0.8)
        assertThat(transformed[candidate1]?.getScore()).isCloseTo(expected, Offset.offset(1e-6))
    }

    @Test
    fun `transform returns original when one candidate is missing vision score`() {
        val config = VisionV2BlendingConfig(
            coefficients = mapOf(
                "INTERCEPT" to 0.0,
                "RANKER_BETA" to 0.5,
                "VISION_BETA" to 0.5,
            ),
        )
        val transformer = MoreFromBrandVisualRelevancePenaltyBoostTransformer(config)

        val candidate1 = createRankingProduct("p_1")
        val candidate2 = createRankingProduct("p_2")

        val visionScore1 = mockCandidateScore(
            0.8,
            LayoutInferenceVisionV21ScoringModel.VISION_V21_SCORER_NAME,
        )
        val originalScore1 = mockCandidateScore(0.4, "MainModel", listOf(visionScore1))
        val originalScore2 = mockCandidateScore(0.7, "MainModel", listOf())

        val candidateSet = CandidateSet(
            mapOf(
                candidate1 to originalScore1,
                candidate2 to originalScore2,
            ),
        )

        val transformed = transformer.transform(candidateSet)

        assertThat(transformed[candidate1]).isSameAs(originalScore1)
        assertThat(transformed[candidate2]).isSameAs(originalScore2)
    }

    @Test
    fun `factory uses VisionV2_1 value model when FBT setting is enabled`() {
        val config = VisionV2BlendingConfig(
            coefficients = mapOf(
                "INTERCEPT" to 0.0,
                "RANKER_BETA" to 0.0,
                "VISION_BETA" to 1.0,
            ),
        )
        val settings = mockk<Settings>()
        val sessionData = mockk<SessionData>()
        val sessionDataProvider = mockk<SessionDataProvider>()
        val context = mockk<MoreFromBrandRankingContext>()
        every { sessionDataProvider.get() } returns sessionData
        every { context.getSource() } returns "more_from_brand"
        every { settings.getAndRecordAssignment(sessionData, VISION_V2_1_IN_PDP_260330) } returns false
        every { settings.getAndRecordAssignment(sessionData, VISION_V2_1_IN_FBT_260702) } returns true
        every { settings.get(VISION_V2_1_PDP_VALUE_MODEL_CONFIG) } returns config

        val transformer = MoreFromBrandVisualRelevancePenaltyBoostTransformerFactory(
            settings = settings,
            sessionDataProvider = sessionDataProvider,
        ).createFromContext(context)

        val candidate = createRankingProduct("p_1")
        val visionV21Score = mockCandidateScore(
            0.8,
            LayoutInferenceVisionV21ScoringModel.VISION_V21_SCORER_NAME,
        )
        val originalScore = mockCandidateScore(0.4, "MainModel", listOf(visionV21Score))
        val transformed = transformer.transform(CandidateSet(mapOf(candidate to originalScore)))

        val expected = logistic(0.8)
        assertThat(transformed[candidate]?.getScore()).isCloseTo(expected, Offset.offset(1e-6))
    }

    @Test
    fun `factory uses VisionV2_1 value model when FBT setting is enabled on collection carousel source`() {
        val config = VisionV2BlendingConfig(
            coefficients = mapOf(
                "INTERCEPT" to 0.0,
                "RANKER_BETA" to 0.0,
                "VISION_BETA" to 1.0,
            ),
        )
        val settings = mockk<Settings>()
        val sessionData = mockk<SessionData>()
        val sessionDataProvider = mockk<SessionDataProvider>()
        val context = mockk<MoreFromBrandRankingContext>()
        every { sessionDataProvider.get() } returns sessionData
        every { context.getSource() } returns "more_from_brand.collection_carousel"
        every { settings.getAndRecordAssignment(sessionData, VISION_V2_1_IN_PDP_260330) } returns false
        every { settings.getAndRecordAssignment(sessionData, VISION_V2_1_IN_FBT_260702) } returns true
        every { settings.get(VISION_V2_1_PDP_VALUE_MODEL_CONFIG) } returns config

        val transformer = MoreFromBrandVisualRelevancePenaltyBoostTransformerFactory(
            settings = settings,
            sessionDataProvider = sessionDataProvider,
        ).createFromContext(context)

        val candidate = createRankingProduct("p_1")
        val visionV21Score = mockCandidateScore(
            0.8,
            LayoutInferenceVisionV21ScoringModel.VISION_V21_SCORER_NAME,
        )
        val originalScore = mockCandidateScore(0.4, "MainModel", listOf(visionV21Score))
        val transformed = transformer.transform(CandidateSet(mapOf(candidate to originalScore)))

        val expected = logistic(0.8)
        assertThat(transformed[candidate]?.getScore()).isCloseTo(expected, Offset.offset(1e-6))
    }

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

    private fun mockCandidateScore(
        score: Double,
        name: String,
        subModelScores: List<CandidateScore> = listOf(),
    ): CandidateScore {
        return object : CandidateScore {
            override fun getScore(): Double = score
            override fun getTypedScore(): CandidateScore.Score = CandidateScore.Score.Known(score)
            override fun getName(): String = name
            override fun getSubModelScores(): List<CandidateScore> = subModelScores
            override fun addToResponseBuilder(builder: CandidateScoreResponseBuilder) {}
        }
    }

    private fun probabilityToLogit(probability: Double): Double {
        val clippedProbability = probability.coerceIn(1e-4, 1.0 - 1e-4)
        return ln(clippedProbability / (1.0 - clippedProbability))
    }

    private fun logistic(x: Double): Double = 1.0 / (1.0 + exp(-x))
}
