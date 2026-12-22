package com.faire.layout.ranking.systems.productbased.morefrombrand.model

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.ranking.RankingProduct
import com.faire.search.ranking.model.CandidateScoringModel
import com.faire.search.ranking.model.candidatescore.CandidateScore
import com.faire.search.ranking.model.candidatescore.ModelCandidateScore
import com.faire.search.scores.DownrankScore
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH_QUERY_UNDERSTANDING_AND_RETRIEVAL)
internal class MoreFromBrandCandidateScorerTest {
    @Test
    fun `batchScoreCandidates without vision scorer returns single sub-model scores`() {
        val cvrModel = mockk<CandidateScoringModel<RankingProduct>>()
        val candidates = listOf(createRankingProduct("p_1"), createRankingProduct("p_2"))
        val cvrScores = listOf(
            ModelCandidateScore(CandidateScore.Score.Known(0.8), "cvr_model"),
            ModelCandidateScore(CandidateScore.Score.Known(0.6), "cvr_model"),
        )
        every { cvrModel.batchScoreCandidates(candidates) } returns cvrScores

        val scorer = MoreFromBrandCandidateScorer(
            conversionGivenImpressionModel = cvrModel,
            visionScorer = null,
            scoringBatchSize = 100,
        )

        val result = scorer.batchScoreCandidates(candidates)

        assertThat(result).hasSize(2)
        assertThat(result[0].getScore()).isEqualTo(0.8)
        assertThat(result[0].getName()).isEqualTo("MORE_FROM_BRAND_FIRST_PASS")
        assertThat(result[0].getSubModelScores()).hasSize(1)
        assertThat(result[0].getSubModelScores()[0].getName()).isEqualTo("cvr_model")

        assertThat(result[1].getScore()).isEqualTo(0.6)
        assertThat(result[1].getSubModelScores()).hasSize(1)
    }

    @Test
    fun `batchScoreCandidates with vision scorer returns compound scores`() {
        val cvrModel = mockk<CandidateScoringModel<RankingProduct>>()
        val visionModel = mockk<CandidateScoringModel<RankingProduct>>()
        val candidates = listOf(createRankingProduct("p_1"), createRankingProduct("p_2"))

        val cvrScores = listOf(
            ModelCandidateScore(CandidateScore.Score.Known(0.8), "cvr_model"),
            ModelCandidateScore(CandidateScore.Score.Known(0.6), "cvr_model"),
        )
        val visionScores = listOf(
            ModelCandidateScore(CandidateScore.Score.Known(0.9), "vision_v21"),
            ModelCandidateScore(CandidateScore.Score.Known(0.3), "vision_v21"),
        )
        every { cvrModel.batchScoreCandidates(candidates) } returns cvrScores
        every { visionModel.batchScoreCandidates(candidates) } returns visionScores

        val scorer = MoreFromBrandCandidateScorer(
            conversionGivenImpressionModel = cvrModel,
            visionScorer = visionModel,
            scoringBatchSize = 100,
        )

        val result = scorer.batchScoreCandidates(candidates)

        assertThat(result).hasSize(2)

        assertThat(result[0].getScore()).isEqualTo(0.8)
        assertThat(result[0].getName()).isEqualTo("MORE_FROM_BRAND_FIRST_PASS")
        assertThat(result[0].getSubModelScores()).hasSize(2)
        assertThat(result[0].getSubModelScores()[0].getName()).isEqualTo("cvr_model")
        assertThat(result[0].getSubModelScores()[0].getScore()).isEqualTo(0.8)
        assertThat(result[0].getSubModelScores()[1].getName()).isEqualTo("vision_v21")
        assertThat(result[0].getSubModelScores()[1].getScore()).isEqualTo(0.9)

        assertThat(result[1].getScore()).isEqualTo(0.6)
        assertThat(result[1].getSubModelScores()).hasSize(2)
        assertThat(result[1].getSubModelScores()[0].getScore()).isEqualTo(0.6)
        assertThat(result[1].getSubModelScores()[1].getScore()).isEqualTo(0.3)
    }

    @Test
    fun `batchScoreCandidates returns fallback scores when cvr model is null`() {
        val scorer = MoreFromBrandCandidateScorer(
            conversionGivenImpressionModel = null,
            visionScorer = null,
            scoringBatchSize = 100,
        )

        val candidates = listOf(createRankingProduct("p_1"))
        val result = scorer.batchScoreCandidates(candidates)

        assertThat(result).hasSize(1)
        assertThat(result[0].getScore()).isEqualTo(0.0)
        assertThat(result[0].getSubModelScores()).isEmpty()
    }

    @Test
    fun `getSubModels includes both CVR and vision when both present`() {
        val cvrModel = mockk<CandidateScoringModel<RankingProduct>>()
        val visionModel = mockk<CandidateScoringModel<RankingProduct>>()

        val scorer = MoreFromBrandCandidateScorer(
            conversionGivenImpressionModel = cvrModel,
            visionScorer = visionModel,
            scoringBatchSize = 100,
        )

        assertThat(scorer.getSubModels()).hasSize(2)
        assertThat(scorer.getSubModels()).containsExactly(cvrModel, visionModel)
    }

    @Test
    fun `getSubModels excludes vision when null`() {
        val cvrModel = mockk<CandidateScoringModel<RankingProduct>>()

        val scorer = MoreFromBrandCandidateScorer(
            conversionGivenImpressionModel = cvrModel,
            visionScorer = null,
            scoringBatchSize = 100,
        )

        assertThat(scorer.getSubModels()).hasSize(1)
        assertThat(scorer.getSubModels()).containsExactly(cvrModel)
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
}
