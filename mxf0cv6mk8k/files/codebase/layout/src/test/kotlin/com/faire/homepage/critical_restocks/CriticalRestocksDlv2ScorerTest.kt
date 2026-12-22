package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.core.time.TestClock
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.NOW
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.RETAILER_TOKEN
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksDlv2BatchDurationMetric
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksDlv2DurationMetric
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksDlv2DurationMetric.Labels.OUTCOME
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksDlv2DurationMetric.Outcome
import com.faire.layout.ranking.LayoutInferenceCandidateScoringModel
import com.faire.layout.ranking.LayoutInferenceConsolidatedRankerDLV2ScoringModel
import com.faire.product.ProductPriceProvider
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.ranking.RankingProduct
import com.faire.search.ranking.RealTimeRankingExecutor
import com.faire.search.ranking.model.candidatescore.CandidateScore
import com.faire.search.ranking.model.candidatescore.ModelCandidateScore
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksDlv2ScorerTest {
    private val retailer = LayoutRetailer(token = RETAILER_TOKEN.id)
    private val brandToken = Token.generate<BRAND>()
    private val brands = mapOf(brandToken to LayoutBrand(token = brandToken.id))
    private val productPriceProvider = mockk<ProductPriceProvider> {
        every { getPublishedPriceOptionTokenAndPrice(any(), any(), any(), any()) } returns null
    }
    private val context = mockk<CriticalRestocksRankingContext>()
    private val rankingContextFactory = mockk<CriticalRestocksRankingContext.Factory> {
        every {
            create(requestId = "request-id", products = any(), retailer = retailer, brands = brands)
        } returns context
    }
    private val scoringModel = mockk<LayoutInferenceCandidateScoringModel<RankingProduct>>()
    private val dlv2Factory = mockk<LayoutInferenceConsolidatedRankerDLV2ScoringModel.Factory> {
        every {
            create<CriticalRestocksFeaturesContext, CriticalRestocksUserInteractionFeaturesContext>(
                context,
                any(),
                any(),
                any(),
            )
        } returns scoringModel
    }
    private val realTimeRankingExecutor = mockk<RealTimeRankingExecutor> {
        every { parallelMap<Any, Any>(any(), any(), any()) } answers {
            firstArg<Collection<Any>>().mapNotNull(thirdArg())
        }
    }
    private val clock = TestClock(NOW)
    private val scorer = CriticalRestocksDlv2Scorer(
        productPriceProvider,
        rankingContextFactory,
        dlv2Factory,
        realTimeRankingExecutor,
        clock,
    )

    @Test
    fun `each candidate gets the dlv2 score returned for it`() {
        val tokens = CriticalRestocksTestData.products(3)
        stubScoresByIndex(tokens)

        val scores = scorer.score("request-id", retailer, tokens.map(::layoutProduct), brands)

        assertThat(scores).isEqualTo(tokens.mapIndexed { index, token -> token to index.toDouble() }.toMap())
    }

    @Test
    fun `candidates are scored in batches of fifty`() {
        val tokens = CriticalRestocksTestData.products(120)
        val batchSizes = stubScoresByIndex(tokens)

        val scores = scorer.score("request-id", retailer, tokens.map(::layoutProduct), brands)

        assertThat(scores).isEqualTo(tokens.mapIndexed { index, token -> token to index.toDouble() }.toMap())
        assertThat(batchSizes).containsExactly(50, 50, 20)
    }

    @Test
    fun `a failing batch fails the whole scoring`() {
        val tokens = CriticalRestocksTestData.products(120)
        val failingToken = tokens.last()
        every { scoringModel.batchScoreCandidates(any()) } answers {
            val batch = firstArg<List<RankingProduct>>()
            check(batch.none { it.token == failingToken }) { "inference failed" }
            batch.map { known(0.0) }
        }

        assertThatThrownBy { scorer.score("request-id", retailer, tokens.map(::layoutProduct), brands) }
            .hasMessage("inference failed")
    }

    @Test
    fun `no candidates are scored without calling inference`() {
        assertThat(scorer.score("request-id", retailer, listOf(), brands)).isEmpty()
        assertThatMetric(CriticalRestocksDlv2DurationMetric).withLabels(OUTCOME.withAnyValue).recordedNoMetrics()
    }

    @Test
    fun `the scoring and each inference batch record how long they took`() {
        val tokens = CriticalRestocksTestData.products(120)
        every { scoringModel.batchScoreCandidates(any()) } answers {
            clock.advance(10)
            firstArg<List<RankingProduct>>().map { known(0.0) }
        }

        scorer.score("request-id", retailer, tokens.map(::layoutProduct), brands)

        assertThatMetric(CriticalRestocksDlv2BatchDurationMetric).hasCountOf(3L).hasSumValueOf(30L)
        assertThatMetric(CriticalRestocksDlv2DurationMetric)
            .withLabels(OUTCOME withValue Outcome.SCORED)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
            .hasSumValueOf(30L)
    }

    @Test
    fun `a failed scoring records its duration as failed`() {
        every { scoringModel.batchScoreCandidates(any()) } answers {
            clock.advance(7)
            error("inference failed")
        }

        assertThatThrownBy {
            scorer.score("request-id", retailer, CriticalRestocksTestData.products(3).map(::layoutProduct), brands)
        }.hasMessage("inference failed")

        assertThatMetric(CriticalRestocksDlv2DurationMetric)
            .withLabels(OUTCOME withValue Outcome.FAILED)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
            .hasSumValueOf(7L)
    }

    private fun stubScoresByIndex(tokens: List<Token<PRODUCT>>): List<Int> {
        val batchSizes = mutableListOf<Int>()
        every { scoringModel.batchScoreCandidates(any()) } answers {
            val batch = firstArg<List<RankingProduct>>()
            batchSizes.add(batch.size)
            batch.map { product -> known(tokens.indexOf(product.token).toDouble()) }
        }
        return batchSizes
    }

    private fun layoutProduct(token: Token<PRODUCT>): LayoutProduct = LayoutProduct(
        token = token.id,
        brandToken = brandToken.id,
        name = "name",
        createdAt = NOW.millis,
    )

    private fun known(score: Double): ModelCandidateScore = ModelCandidateScore(CandidateScore.Score.Known(score), "dlv2")
}
