package com.faire.homepage.critical_restocks

import com.faire.api.RuntimeTimeoutException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.core.time.TestClock
import com.faire.homepage.critical_restocks.CriticalRestocksHomepageCacheLookup.Miss
import com.faire.homepage.critical_restocks.CriticalRestocksHomepageCacheLookup.NotUsed
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Arm
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Selected
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.BELOW_GATE
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.BELOW_MIN_BRANDS
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.DISABLED
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.ERROR
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.NO_SCORES
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.POS_LINKED
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.SCORE_STALE
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.SCORE_UNAVAILABLE
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Suppressed
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.NOW
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.REQUEST
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.THRESHOLDS
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksAdmittedMetric
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksAdmittedMetric.Labels.ARM
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksOutcomeMetric
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksOutcomeMetric.Labels.OUTCOME
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksOutcomeMetric.Outcome
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksRankingOutcomeMetric
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksSelectDurationMetric
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksSelectDurationMetric.Labels.EXIT_STAGE
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksSelectTimeoutMetric
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksSelectTimeoutMetric.Labels.STAGE
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksSelectionMetricsRecorder
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksStage
import com.faire.proto.data.RankingCandidateDebugStepInfo
import com.faire.settings.HomePageSetting.HOMEPAGE_CRITICAL_RESTOCKS_XP_RELAUNCH_261119
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Named
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.time.Duration
import java.util.stream.Stream
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksRankingOutcomeMetric.Labels.OUTCOME as RANKING_OUTCOME
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksRankingOutcomeMetric.Outcome as RankingOutcome

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksSelectionProducerTest {
    private val settings = mockk<Settings> {
        every { get(REQUEST.retailerSessionData, HOMEPAGE_CRITICAL_RESTOCKS_XP_RELAUNCH_261119) } returns true
    }
    private val clock = TestClock(NOW)
    private val storedFeedScores = mutableMapOf<Token<RETAILER>, Map<Token<PRODUCT>, Double>>()
    private var lastPutComputedAt: DateTime? = null
    private var lastPutTtl: Duration? = null
    private var putCount = 0
    private val scoresCache = mockk<CriticalRestocksDlv2ScoresCache> {
        every { put(any(), any(), any(), any()) } answers {
            storedFeedScores[firstArg()] = thirdArg()
            lastPutComputedAt = secondArg()
            lastPutTtl = arg(3)
            putCount++
        }
        every { clear(any(), any()) } answers { storedFeedScores.remove(firstArg()) }
    }
    private val eligibleCandidatesProducer = CriticalRestocksEligibleCandidatesProducer()
    private val producer = CriticalRestocksSelectionProducer(
        settings = settings,
        metricsRecorder = CriticalRestocksSelectionMetricsRecorder(clock),
        scoresCache = scoresCache,
    )

    @Test
    fun `a not-requested purchase gate selects nothing and records no outcome or duration`() {
        val result = select(Result.success(CriticalRestocksPurchaseGateResult.NotRequested))

        assertThat(result).isNull()
        assertThatMetric(CriticalRestocksOutcomeMetric).withLabels(OUTCOME.withAnyValue).recordedNoMetrics()
        assertThatMetric(CriticalRestocksSelectDurationMetric).withLabels(EXIT_STAGE.withAnyValue).recordedNoMetrics()
    }

    @Test
    fun `a failed for-sale or delisting read returns error`() {
        val failure = IllegalStateException("replica")

        assertThat(select(CriticalRestocksTestData.purchased(CriticalRestocksTestData.products(7)), forSale = Result.failure(failure)))
            .isEqualTo(Suppressed(ERROR))
        assertThat(select(CriticalRestocksTestData.purchased(CriticalRestocksTestData.products(7)), delisted = Result.failure(failure)))
            .isEqualTo(Suppressed(ERROR))
    }

    @Test
    fun `seven treatment products are ranked by due_final desc with the score run's date`() {
        val products = CriticalRestocksTestData.products(7)
        val scoreRun = NOW.minusHours(6)

        val result = select(
            CriticalRestocksTestData.purchased(products),
            dueScoreGate = scored(computedAt = scoreRun),
        ) as Selected

        assertThat(result.arm).isEqualTo(Arm.TREATMENT)
        assertThat(result.dueScoresComputedAt).isEqualTo(scoreRun)
        assertThat(result.products.map { it.productToken to it.dueFinal })
            .isEqualTo(products.mapIndexed { index, token -> token to CriticalRestocksTestData.dueFinal(index) })
        assertThat(result.products).allSatisfy { assertThat(it.pinned).isFalse() }
    }

    @Test
    fun `each selected product carries the brand of its candidate`() {
        val brandA = Token.generate<BRAND>()
        val brandB = Token.generate<BRAND>()
        val products = CriticalRestocksTestData.products(THRESHOLDS.renderGate)
        val candidates = products.mapIndexed { index, token ->
            candidate(token, dueFinal = 0.3 - index * 0.01, brandToken = if (index % 2 == 0) brandA else brandB)
        }

        val result = select(passed(candidates)) as Selected

        assertThat(result.products.associate { it.productToken to it.brandToken })
            .isEqualTo(candidates.associate { it.productToken to it.brandToken })
    }

    @Test
    fun `the control arm still selects the products`() {
        every { settings.get(REQUEST.retailerSessionData, HOMEPAGE_CRITICAL_RESTOCKS_XP_RELAUNCH_261119) } returns false

        assertThat((select(CriticalRestocksTestData.purchased(CriticalRestocksTestData.products(7))) as Selected).arm)
            .isEqualTo(Arm.CONTROL)
    }

    @Test
    fun `products not for sale are dropped before the gate`() {
        val products = CriticalRestocksTestData.products(THRESHOLDS.renderGate)

        val result = select(CriticalRestocksTestData.purchased(products), forSale = forSale(products.drop(1)))

        assertThat(result).isEqualTo(Suppressed(BELOW_GATE))
    }

    @Test
    fun `delisted products are dropped before the gate`() {
        val products = CriticalRestocksTestData.products(THRESHOLDS.renderGate)

        val result = select(CriticalRestocksTestData.purchased(products), delisted = delisted(products.take(1)))

        assertThat(result).isEqualTo(Suppressed(BELOW_GATE))
    }

    @Test
    fun `products already in the cart are dropped from the selection`() {
        val products = CriticalRestocksTestData.products(8)

        val result = select(CriticalRestocksTestData.purchased(products), cart = cartProducts(products.take(1)))

        assertThat((result as Selected).products.map { it.productToken }).isEqualTo(products.drop(1))
    }

    @Test
    fun `products in the cart are dropped before the gate`() {
        val products = CriticalRestocksTestData.products(THRESHOLDS.renderGate)

        val result = select(CriticalRestocksTestData.purchased(products), cart = cartProducts(products.take(1)))

        assertThat(result).isEqualTo(Suppressed(BELOW_GATE))
    }

    @Test
    fun `a failed or timed-out cart read leaves the selection unchanged`() {
        val products = CriticalRestocksTestData.products(7)

        val failed = select(CriticalRestocksTestData.purchased(products), cart = Result.failure(IllegalStateException("replica")))
        val timedOut = select(CriticalRestocksTestData.purchased(products), cart = Result.failure(RuntimeTimeoutException("cart")))

        assertThat((failed as Selected).products.map { it.productToken }).isEqualTo(products)
        assertThat((timedOut as Selected).products.map { it.productToken }).isEqualTo(products)
        assertThatMetric(CriticalRestocksSelectTimeoutMetric).withLabels(STAGE.withAnyValue).recordedNoMetrics()
    }

    @Test
    fun `an empty cart leaves the selection unchanged`() {
        val products = CriticalRestocksTestData.products(7)

        val result = select(CriticalRestocksTestData.purchased(products), cart = Result.success(CriticalRestocksCartProducts.NONE))

        assertThat((result as Selected).products.map { it.productToken }).isEqualTo(products)
    }

    @Test
    fun `ties on due_final rank the most recent Faire order first, then the product token`() {
        val products = CriticalRestocksTestData.products(7)
        val candidates = products.map { candidate(it, lastOrderedAt = NOW.minusDays(10)) }
            .dropLast(1) + candidate(products[6], lastOrderedAt = NOW.minusDays(2))

        val ranked = (select(passed(candidates)) as Selected).products.map { it.productToken }

        assertThat(ranked).isEqualTo(listOf(products[6]) + products.take(6).sortedBy { it.id })
    }

    @Test
    fun `a brand has at most two tiles in the first six selected products`() {
        val brand = Token.generate<BRAND>()
        val strongBrand = CriticalRestocksTestData.products(4).mapIndexed { index, token ->
            candidate(token, dueFinal = 0.5 - index * 0.01, brandToken = brand)
        }
        val others = CriticalRestocksTestData.products(4).mapIndexed { index, token ->
            candidate(token, dueFinal = 0.1 - index * 0.01)
        }

        val ranked = (select(passed(strongBrand + others)) as Selected).products.map { it.productToken }

        assertThat(ranked.take(6).count { token -> strongBrand.any { it.productToken == token } }).isEqualTo(2)
        assertThat(ranked).hasSize(8)
    }

    @Test
    fun `dlv2 scores order the selection, stay with their products, and record the dlv2 ranking outcome`() {
        val candidates = dueOrderedCandidates(7)
        val unscoredToken = candidates.last().productToken
        val scoredCandidates = candidates.dropLast(1)
        val scores = scoredCandidates.mapIndexed { index, candidate -> candidate.productToken to index * 0.1 }.toMap()

        val result = select(passed(candidates), dlv2 = Result.success(CriticalRestocksDlv2Result.Scored(scores)))

        val expected = scoredCandidates.reversed().map { it.productToken to scores.getValue(it.productToken) } +
            (unscoredToken to null)
        assertThat((result as Selected).products.map { it.productToken to it.dlv2Score })
            .containsExactlyElementsOf(expected)
        assertThatMetric(CriticalRestocksRankingOutcomeMetric)
            .withLabels(RANKING_OUTCOME withValue RankingOutcome.DLV2)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `selected products carry their ranking steps when debug info is requested`() {
        val candidates = dueOrderedCandidates(7)
        val scores = candidates.mapIndexed { index, candidate -> candidate.productToken to index * 0.1 }.toMap()

        val result = select(
            passed(candidates),
            request = REQUEST.copy(returnRankingDebugInfo = true),
            dlv2 = Result.success(CriticalRestocksDlv2Result.Scored(scores)),
        ) as Selected

        assertThat(result.products.first().rankingDebugInfo!!.steps).containsExactly(
            RankingCandidateDebugStepInfo(name = "dueFinal", positionAfterStep = 6, scoreAfterStep = 0.3 - 6 * 0.01),
            RankingCandidateDebugStepInfo(name = "dlv2", positionAfterStep = 0, scoreAfterStep = 6 * 0.1),
        )
        assertThat(result.products).allSatisfy { assertThat(it.rankingDebugInfo).isNotNull() }
    }

    @Test
    fun `selected products carry no ranking steps unless debug info is requested`() {
        val result = select(passed(dueOrderedCandidates(7))) as Selected

        assertThat(result.products).allSatisfy { assertThat(it.rankingDebugInfo).isNull() }
    }

    @Test
    fun `a dlv2 call that scored nothing keeps the due order and records its own ranking outcome`() {
        val candidates = dueOrderedCandidates(7)

        val result = select(passed(candidates), dlv2 = Result.success(CriticalRestocksDlv2Result.Scored(mapOf())))

        assertThat((result as Selected).products.map { it.productToken }).isEqualTo(candidates.map { it.productToken })
        assertThatMetric(CriticalRestocksRankingOutcomeMetric)
            .withLabels(RANKING_OUTCOME withValue RankingOutcome.DLV2_NO_SCORES)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `scores for products that are not among the final candidates count as no scores`() {
        val candidates = dueOrderedCandidates(7)
        val unrelatedScores = CriticalRestocksTestData.products(3).associateWith { 0.9 }

        val result = select(
            passed(candidates),
            dlv2 = Result.success(CriticalRestocksDlv2Result.Scored(unrelatedScores)),
        )

        assertThat((result as Selected).products.map { it.productToken }).isEqualTo(candidates.map { it.productToken })
        assertThatMetric(CriticalRestocksRankingOutcomeMetric)
            .withLabels(RANKING_OUTCOME withValue RankingOutcome.DLV2_NO_SCORES)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a missing request id keeps the due order and records its own ranking outcome`() {
        val candidates = dueOrderedCandidates(7)

        val result = select(passed(candidates), dlv2 = Result.success(CriticalRestocksDlv2Result.MissingRequestId))

        assertThat((result as Selected).products.map { it.productToken }).isEqualTo(candidates.map { it.productToken })
        assertThatMetric(CriticalRestocksRankingOutcomeMetric)
            .withLabels(RANKING_OUTCOME withValue RankingOutcome.MISSING_REQUEST_ID)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `without dlv2 the selection keeps the due order and records the disabled ranking outcome`() {
        val candidates = dueOrderedCandidates(7)

        val result = select(passed(candidates))

        assertThat((result as Selected).products.map { it.productToken }).isEqualTo(candidates.map { it.productToken })
        assertThatMetric(CriticalRestocksRankingOutcomeMetric)
            .withLabels(RANKING_OUTCOME withValue RankingOutcome.DISABLED)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a timed-out dlv2 call falls back to the due order and counts a ranking timeout`() {
        val candidates = dueOrderedCandidates(7)

        val result = select(passed(candidates), dlv2 = Result.failure(RuntimeTimeoutException("dlv2")))

        assertThat((result as Selected).products.map { it.productToken }).isEqualTo(candidates.map { it.productToken })
        assertThatMetric(CriticalRestocksRankingOutcomeMetric)
            .withLabels(RANKING_OUTCOME withValue RankingOutcome.TIMEOUT)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
        assertThatMetric(CriticalRestocksSelectTimeoutMetric)
            .withLabels(STAGE withValue CriticalRestocksStage.RANKING)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a failed dlv2 call falls back to the due order without counting a timeout`() {
        val candidates = dueOrderedCandidates(7)

        val result = select(passed(candidates), dlv2 = Result.failure(IllegalStateException("inference")))

        assertThat(result).isInstanceOf(Selected::class.java)
        assertThatMetric(CriticalRestocksRankingOutcomeMetric)
            .withLabels(RANKING_OUTCOME withValue RankingOutcome.ERROR)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
        assertThatMetric(CriticalRestocksSelectTimeoutMetric).withLabels(STAGE.withAnyValue).recordedNoMetrics()
    }

    @Test
    fun `cached homepage scores order the feed selection like fresh scores without recording a ranking outcome`() {
        val candidates = dueOrderedCandidates(7)
        val scores = candidates.mapIndexed { index, candidate -> candidate.productToken to index * 0.1 }.toMap()

        val cached = select(passed(candidates), dlv2 = Result.success(CriticalRestocksDlv2Result.Cached(scores)))

        assertThat((cached as Selected).products.map { it.productToken })
            .isEqualTo(candidates.reversed().map { it.productToken })
        assertThatMetric(CriticalRestocksRankingOutcomeMetric).withLabels(RANKING_OUTCOME.withAnyValue).recordedNoMetrics()
    }

    @Test
    fun `dlv2 scores the selection ranked with are stored for the home feed`() {
        val candidates = dueOrderedCandidates(7)
        val scores = candidates.mapIndexed { index, candidate -> candidate.productToken to index * 0.1 }.toMap()

        select(passed(candidates), dlv2 = Result.success(CriticalRestocksDlv2Result.Scored(scores)))

        assertThat(storedFeedScores).containsExactlyEntriesOf(mapOf(REQUEST.retailerToken to scores))
    }

    @ParameterizedTest
    @MethodSource("rankingsWithoutFreshScores")
    fun `a homepage selection ranked without fresh dlv2 scores clears the scores stored for the feed`(
        dlv2: () -> Result<CriticalRestocksDlv2Result>,
    ) {
        val candidates = dueOrderedCandidates(7)
        storedFeedScores[REQUEST.retailerToken] = candidates.associate { it.productToken to 0.5 }

        select(passed(candidates), dlv2 = dlv2())

        assertThat(storedFeedScores).isEmpty()
    }

    @Test
    fun `a timed-out dlv2 call does not clear cached scores`() {
        val candidates = dueOrderedCandidates(7)
        val earlierScores = candidates.associate { it.productToken to 0.5 }
        storedFeedScores[REQUEST.retailerToken] = earlierScores

        select(passed(candidates), dlv2 = Result.failure(RuntimeTimeoutException("dlv2")))

        assertThat(storedFeedScores).containsExactlyEntriesOf(mapOf(REQUEST.retailerToken to earlierScores))
    }

    @Test
    fun `a timed-out dlv2 call ranks with the stored scores the homepage lookup read so the carousel and feed agree`() {
        val candidates = dueOrderedCandidates(7)
        val storedScores = candidates.mapIndexed { index, candidate -> candidate.productToken to index * 0.1 }.toMap()

        val result = select(
            passed(candidates),
            dlv2 = Result.failure(RuntimeTimeoutException("dlv2")),
            homepageCacheLookup = Result.success(Miss(storedScores)),
        )

        assertThat((result as Selected).products.map { it.productToken })
            .isEqualTo(candidates.reversed().map { it.productToken })
        assertThat(storedFeedScores).isEmpty()
        assertThatMetric(CriticalRestocksRankingOutcomeMetric)
            .withLabels(RANKING_OUTCOME withValue RankingOutcome.TIMEOUT)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `dlv2 being off leaves the stored scores alone because the feed does not read them`() {
        val candidates = dueOrderedCandidates(7)
        val earlierScores = candidates.associate { it.productToken to 0.5 }
        storedFeedScores[REQUEST.retailerToken] = earlierScores

        select(passed(candidates), dlv2 = Result.success(CriticalRestocksDlv2Result.NotUsed))

        assertThat(storedFeedScores).containsExactlyEntriesOf(mapOf(REQUEST.retailerToken to earlierScores))
    }

    @Test
    fun `the feed selection leaves the stored scores alone`() {
        val candidates = dueOrderedCandidates(7)
        val homepageScores = candidates.associate { it.productToken to 0.5 }
        storedFeedScores[REQUEST.retailerToken] = homepageScores

        select(passed(candidates), dlv2 = Result.success(CriticalRestocksDlv2Result.Cached(homepageScores)))
        select(passed(candidates), dlv2 = Result.success(CriticalRestocksDlv2Result.CacheMiss))

        assertThat(storedFeedScores).containsExactlyEntriesOf(mapOf(REQUEST.retailerToken to homepageScores))
    }

    @Test
    fun `a feed cache miss keeps the due order without recording a ranking outcome`() {
        val candidates = dueOrderedCandidates(7)

        val result = select(passed(candidates), dlv2 = Result.success(CriticalRestocksDlv2Result.CacheMiss))

        assertThat((result as Selected).products.map { it.productToken }).isEqualTo(candidates.map { it.productToken })
        assertThatMetric(CriticalRestocksRankingOutcomeMetric).withLabels(RANKING_OUTCOME.withAnyValue).recordedNoMetrics()
    }

    @Test
    fun `a suppressed selection records no ranking outcome`() {
        select(passed(CriticalRestocksTestData.products(THRESHOLDS.renderGate - 1).map { candidate(it) }))

        assertThatMetric(CriticalRestocksRankingOutcomeMetric).withLabels(RANKING_OUTCOME.withAnyValue).recordedNoMetrics()
    }

    @Test
    fun `capped requests return 30 in a fixed order and uncapped requests return all 35`() {
        val products = CriticalRestocksTestData.products(35)

        val capped = (select(CriticalRestocksTestData.purchased(products)) as Selected).products.map { it.productToken }
        val uncapped = (select(CriticalRestocksTestData.purchased(products), request = REQUEST.copy(uncapped = true)) as Selected).products

        assertThat(capped).isEqualTo(products.take(30))
        assertThat(uncapped.map { it.productToken }).isEqualTo(products)
    }

    @Test
    fun `fewer than six orderable products return below_gate and six pass`() {
        assertThat(select(passed(CriticalRestocksTestData.products(5).map { candidate(it) }))).isEqualTo(Suppressed(BELOW_GATE))
        assertThat(select(passed(CriticalRestocksTestData.products(6).map { candidate(it) }))).isInstanceOf(Selected::class.java)
    }

    @Test
    fun `six products from one brand return below_min_brands and six across two brands pass`() {
        val brandA = Token.generate<BRAND>()
        val brandB = Token.generate<BRAND>()
        val products = CriticalRestocksTestData.products(6)

        val singleBrand = select(passed(products.map { candidate(it, brandToken = brandA) }))
        val twoBrands = select(
            passed(products.mapIndexed { index, token -> candidate(token, brandToken = if (index < 5) brandA else brandB) }),
        )

        assertThat(singleBrand).isEqualTo(Suppressed(BELOW_MIN_BRANDS))
        assertThat(twoBrands).isInstanceOf(Selected::class.java)
    }

    @Test
    fun `a brand whose only product is not for sale does not count toward the brand minimum`() {
        val brandA = Token.generate<BRAND>()
        val products = CriticalRestocksTestData.products(7)
        val candidates = products.mapIndexed { index, token ->
            candidate(token, brandToken = if (index < 6) brandA else Token.generate())
        }

        val result = select(passed(candidates), forSale = forSale(products.take(6)))

        assertThat(result).isEqualTo(Suppressed(BELOW_MIN_BRANDS))
    }

    @Test
    fun `the brand minimum follows the configured min brands`() {
        val brand = Token.generate<BRAND>()
        val candidates = CriticalRestocksTestData.products(6).map { candidate(it, brandToken = brand) }

        val result = select(
            Result.success(
                CriticalRestocksPurchaseGateResult.Passed(thresholds = THRESHOLDS.copy(minBrands = 1), candidates = candidates),
            ),
        )

        assertThat(result).isInstanceOf(Selected::class.java)
    }

    @Test
    fun `an uncapped request skips the brand minimum`() {
        val brand = Token.generate<BRAND>()
        val candidates = CriticalRestocksTestData.products(6).map { candidate(it, brandToken = brand) }

        assertThat(select(passed(candidates), request = REQUEST.copy(uncapped = true))).isInstanceOf(Selected::class.java)
    }

    @Test
    fun `an uncapped request with nothing orderable selects an empty list`() {
        val result = select(
            CriticalRestocksTestData.purchased(CriticalRestocksTestData.products(3)),
            request = REQUEST.copy(uncapped = true),
            forSale = forSale(listOf()),
        )

        assertThat((result as Selected).products).isEmpty()
    }

    @Test
    fun `no request selects nothing and records no outcome, duration or timeout`() {
        val eligible = eligibleCandidatesProducer.produces(
            request = null,
            posLink = Result.failure(RuntimeTimeoutException("pos link")),
            dueScoreGate = scored(),
            purchaseGate = CriticalRestocksTestData.purchased(CriticalRestocksTestData.products(7)),
            forSaleProducts = forSale(CriticalRestocksTestData.products(7)),
            delistedProducts = Result.failure(RuntimeTimeoutException("delisted")),
            cartProducts = cartProducts(listOf()),
        )
        val result = producer.produces(
            eligibleCandidates = eligible,
            dlv2Result = Result.success(CriticalRestocksDlv2Result.NotUsed),
            homepageCacheLookup = Result.success(NotUsed),
        )

        assertThat(result).isNull()
        assertThatMetric(CriticalRestocksOutcomeMetric).withLabels(OUTCOME.withAnyValue).recordedNoMetrics()
        assertThatMetric(CriticalRestocksSelectDurationMetric).withLabels(EXIT_STAGE.withAnyValue).recordedNoMetrics()
        assertThatMetric(CriticalRestocksSelectTimeoutMetric).withLabels(STAGE.withAnyValue).recordedNoMetrics()
    }

    @Test
    fun `a disabled due-score gate records disabled under the disabled stage`() {
        val result = select(
            Result.success(CriticalRestocksPurchaseGateResult.Suppressed(DISABLED)),
            dueScoreGate = Result.success(CriticalRestocksDueScoreGateResult.Suppressed(DISABLED)),
        )

        assertThat(result).isEqualTo(Suppressed(DISABLED))
        assertThatMetric(CriticalRestocksOutcomeMetric)
            .withLabels(OUTCOME withValue Outcome.DISABLED)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
        assertThatMetric(CriticalRestocksSelectDurationMetric)
            .withLabels(EXIT_STAGE withValue CriticalRestocksStage.DISABLED)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a suppressed due-score gate records its reason under the due_scores stage`() {
        val result = select(
            Result.success(CriticalRestocksPurchaseGateResult.Suppressed(NO_SCORES)),
            dueScoreGate = Result.success(CriticalRestocksDueScoreGateResult.Suppressed(NO_SCORES)),
        )

        assertThat(result).isEqualTo(Suppressed(NO_SCORES))
        assertThatMetric(CriticalRestocksOutcomeMetric)
            .withLabels(OUTCOME withValue Outcome.NO_SCORES)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
        assertThatMetric(CriticalRestocksSelectDurationMetric)
            .withLabels(EXIT_STAGE withValue CriticalRestocksStage.DUE_SCORES)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a stale due-score gate records score_stale under the due_scores stage`() {
        val result = select(
            Result.success(CriticalRestocksPurchaseGateResult.Suppressed(SCORE_STALE)),
            dueScoreGate = Result.success(CriticalRestocksDueScoreGateResult.Suppressed(SCORE_STALE)),
        )

        assertThat(result).isEqualTo(Suppressed(SCORE_STALE))
        assertThatMetric(CriticalRestocksOutcomeMetric)
            .withLabels(OUTCOME withValue Outcome.SCORE_STALE)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
        assertThatMetric(CriticalRestocksSelectDurationMetric)
            .withLabels(EXIT_STAGE withValue CriticalRestocksStage.DUE_SCORES)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a timed-out due-score read records a due_scores timeout`() {
        select(
            Result.success(CriticalRestocksPurchaseGateResult.Suppressed(SCORE_UNAVAILABLE)),
            dueScoreGate = Result.failure(RuntimeTimeoutException("due scores")),
        )

        assertThatMetric(CriticalRestocksSelectTimeoutMetric)
            .withLabels(STAGE withValue CriticalRestocksStage.DUE_SCORES)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a failed due-score read records score_unavailable under the due_scores stage`() {
        val result = select(
            Result.success(CriticalRestocksPurchaseGateResult.Suppressed(SCORE_UNAVAILABLE)),
            dueScoreGate = Result.failure(IllegalStateException("dynamo")),
        )

        assertThat(result).isEqualTo(Suppressed(SCORE_UNAVAILABLE))
        assertThatMetric(CriticalRestocksOutcomeMetric)
            .withLabels(OUTCOME withValue Outcome.SCORE_UNAVAILABLE)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
        assertThatMetric(CriticalRestocksSelectDurationMetric)
            .withLabels(EXIT_STAGE withValue CriticalRestocksStage.DUE_SCORES)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `too few due products record below_gate under the due_scores stage`() {
        val result = select(
            Result.success(CriticalRestocksPurchaseGateResult.Suppressed(BELOW_GATE)),
            dueScoreGate = Result.success(CriticalRestocksDueScoreGateResult.Suppressed(BELOW_GATE)),
        )

        assertThat(result).isEqualTo(Suppressed(BELOW_GATE))
        assertThatMetric(CriticalRestocksOutcomeMetric)
            .withLabels(OUTCOME withValue Outcome.BELOW_GATE)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
        assertThatMetric(CriticalRestocksSelectDurationMetric)
            .withLabels(EXIT_STAGE withValue CriticalRestocksStage.DUE_SCORES)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a failed due-score read counts no timeout`() {
        select(
            Result.success(CriticalRestocksPurchaseGateResult.Suppressed(SCORE_UNAVAILABLE)),
            dueScoreGate = Result.failure(IllegalStateException("dynamo")),
        )

        assertThatMetric(CriticalRestocksSelectTimeoutMetric).withLabels(STAGE.withAnyValue).recordedNoMetrics()
    }

    @Test
    fun `too few recent purchases record below_gate under the purchases stage`() {
        val result = select(Result.success(CriticalRestocksPurchaseGateResult.Suppressed(BELOW_GATE)))

        assertThat(result).isEqualTo(Suppressed(BELOW_GATE))
        assertThatMetric(CriticalRestocksOutcomeMetric)
            .withLabels(OUTCOME withValue Outcome.BELOW_GATE)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
        assertThatMetric(CriticalRestocksSelectDurationMetric)
            .withLabels(EXIT_STAGE withValue CriticalRestocksStage.PURCHASES)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a selection records the admitted outcome`() {
        select(CriticalRestocksTestData.purchased(CriticalRestocksTestData.products(7)))

        assertThatMetric(CriticalRestocksOutcomeMetric)
            .withLabels(OUTCOME withValue Outcome.ADMITTED)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a treatment selection records only the treatment arm`() {
        select(CriticalRestocksTestData.purchased(CriticalRestocksTestData.products(7)))

        assertThatMetric(CriticalRestocksAdmittedMetric)
            .withLabels(ARM withValue Arm.TREATMENT)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a control selection records only the control arm`() {
        every { settings.get(REQUEST.retailerSessionData, HOMEPAGE_CRITICAL_RESTOCKS_XP_RELAUNCH_261119) } returns false

        select(CriticalRestocksTestData.purchased(CriticalRestocksTestData.products(7)))

        assertThatMetric(CriticalRestocksAdmittedMetric)
            .withLabels(ARM withValue Arm.CONTROL)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a selection records the time since the request started under the complete stage`() {
        val request = REQUEST.copy(startedAtNanos = clock.nanoTime())
        clock.advance(12)

        select(CriticalRestocksTestData.purchased(CriticalRestocksTestData.products(7)), request = request)

        assertThatMetric(CriticalRestocksSelectDurationMetric)
            .withLabels(EXIT_STAGE withValue CriticalRestocksStage.COMPLETE)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
            .hasSumValueOf(12L)
    }

    @Test
    fun `too few orderable products record below_gate under the orderability stage`() {
        val products = CriticalRestocksTestData.products(THRESHOLDS.renderGate)

        select(CriticalRestocksTestData.purchased(products), forSale = forSale(products.drop(1)))

        assertThatMetric(CriticalRestocksOutcomeMetric)
            .withLabels(OUTCOME withValue Outcome.BELOW_GATE)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
        assertThatMetric(CriticalRestocksSelectDurationMetric)
            .withLabels(EXIT_STAGE withValue CriticalRestocksStage.ORDERABILITY)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `too few brands record below_min_brands under the orderability stage`() {
        val brand = Token.generate<BRAND>()

        select(passed(CriticalRestocksTestData.products(THRESHOLDS.renderGate).map { candidate(it, brandToken = brand) }))

        assertThatMetric(CriticalRestocksOutcomeMetric)
            .withLabels(OUTCOME withValue Outcome.BELOW_MIN_BRANDS)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
        assertThatMetric(CriticalRestocksSelectDurationMetric)
            .withLabels(EXIT_STAGE withValue CriticalRestocksStage.ORDERABILITY)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a failed purchases read records error under the purchases stage`() {
        val result = select(Result.failure(IllegalStateException("replica")))

        assertThat(result).isEqualTo(Suppressed(ERROR))
        assertThatMetric(CriticalRestocksOutcomeMetric)
            .withLabels(OUTCOME withValue Outcome.ERROR)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
        assertThatMetric(CriticalRestocksSelectDurationMetric)
            .withLabels(EXIT_STAGE withValue CriticalRestocksStage.PURCHASES)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a timed-out purchases read records a purchases timeout`() {
        select(Result.failure(RuntimeTimeoutException("purchases")))

        assertThatMetric(CriticalRestocksSelectTimeoutMetric)
            .withLabels(STAGE withValue CriticalRestocksStage.PURCHASES)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a failed for-sale read records error under the orderability stage`() {
        val result = select(
            CriticalRestocksTestData.purchased(CriticalRestocksTestData.products(7)),
            forSale = Result.failure(IllegalStateException("replica")),
        )

        assertThat(result).isEqualTo(Suppressed(ERROR))
        assertThatMetric(CriticalRestocksOutcomeMetric)
            .withLabels(OUTCOME withValue Outcome.ERROR)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
        assertThatMetric(CriticalRestocksSelectDurationMetric)
            .withLabels(EXIT_STAGE withValue CriticalRestocksStage.ORDERABILITY)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a failed delisting read records error under the orderability stage`() {
        val result = select(
            CriticalRestocksTestData.purchased(CriticalRestocksTestData.products(7)),
            delisted = Result.failure(IllegalStateException("replica")),
        )

        assertThat(result).isEqualTo(Suppressed(ERROR))
        assertThatMetric(CriticalRestocksOutcomeMetric)
            .withLabels(OUTCOME withValue Outcome.ERROR)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
        assertThatMetric(CriticalRestocksSelectDurationMetric)
            .withLabels(EXIT_STAGE withValue CriticalRestocksStage.ORDERABILITY)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a timed-out for-sale read records an orderability timeout`() {
        select(
            CriticalRestocksTestData.purchased(CriticalRestocksTestData.products(7)),
            forSale = Result.failure(RuntimeTimeoutException("for sale")),
        )

        assertThatMetric(CriticalRestocksSelectTimeoutMetric)
            .withLabels(STAGE withValue CriticalRestocksStage.ORDERABILITY)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a delisting timeout counts against the orderability stage even when the for-sale read also failed`() {
        select(
            CriticalRestocksTestData.purchased(CriticalRestocksTestData.products(7)),
            forSale = Result.failure(IllegalStateException("replica")),
            delisted = Result.failure(RuntimeTimeoutException("delisted")),
        )

        assertThatMetric(CriticalRestocksSelectTimeoutMetric)
            .withLabels(STAGE withValue CriticalRestocksStage.ORDERABILITY)
            .hasCountOf(1)
    }

    @Test
    fun `a pos-linked retailer is suppressed before the experiment is read`() {
        val result = select(
            CriticalRestocksTestData.purchased(CriticalRestocksTestData.products(7)),
            posLink = Result.success(CriticalRestocksPosLink(linked = true)),
        )

        assertThat(result).isEqualTo(Suppressed(POS_LINKED))
        verify(exactly = 0) {
            settings.get(REQUEST.retailerSessionData, HOMEPAGE_CRITICAL_RESTOCKS_XP_RELAUNCH_261119)
        }
        assertThatMetric(CriticalRestocksAdmittedMetric).withLabels(ARM.withAnyValue).recordedNoMetrics()
    }

    @Test
    fun `a pos-linked retailer records pos_linked under the pos_link stage`() {
        select(
            CriticalRestocksTestData.purchased(CriticalRestocksTestData.products(7)),
            posLink = Result.success(CriticalRestocksPosLink(linked = true)),
        )

        assertThatMetric(CriticalRestocksOutcomeMetric)
            .withLabels(OUTCOME withValue Outcome.POS_LINKED)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
        assertThatMetric(CriticalRestocksSelectDurationMetric)
            .withLabels(EXIT_STAGE withValue CriticalRestocksStage.POS_LINK)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `a failed pos-link lookup fails closed before the experiment is read`() {
        val result = select(
            CriticalRestocksTestData.purchased(CriticalRestocksTestData.products(7)),
            posLink = Result.failure(IllegalStateException("replica")),
        )

        assertThat(result).isEqualTo(Suppressed(ERROR))
        verify(exactly = 0) {
            settings.get(REQUEST.retailerSessionData, HOMEPAGE_CRITICAL_RESTOCKS_XP_RELAUNCH_261119)
        }
        assertThatMetric(CriticalRestocksOutcomeMetric)
            .withLabels(OUTCOME withValue Outcome.ERROR)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
        assertThatMetric(CriticalRestocksSelectDurationMetric)
            .withLabels(EXIT_STAGE withValue CriticalRestocksStage.POS_LINK)
            .hasCountOf(1L)
            .recordedNoOtherMetrics()
        assertThatMetric(CriticalRestocksSelectTimeoutMetric).withLabels(STAGE.withAnyValue).recordedNoMetrics()
    }

    @Test
    fun `a timed-out pos-link lookup fails closed and records a pos_link timeout`() {
        val result = select(
            CriticalRestocksTestData.purchased(CriticalRestocksTestData.products(7)),
            posLink = Result.failure(RuntimeTimeoutException("pos link")),
        )

        assertThat(result).isEqualTo(Suppressed(ERROR))
        verify(exactly = 0) {
            settings.get(REQUEST.retailerSessionData, HOMEPAGE_CRITICAL_RESTOCKS_XP_RELAUNCH_261119)
        }
        assertThatMetric(CriticalRestocksSelectTimeoutMetric)
            .withLabels(STAGE withValue CriticalRestocksStage.POS_LINK)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
        assertThatMetric(CriticalRestocksOutcomeMetric)
            .withLabels(OUTCOME withValue Outcome.ERROR)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `homepage cached dlv2 scores rank products, record DLV2_CACHED, and do not rewrite the cache`() {
        val candidates = dueOrderedCandidates(THRESHOLDS.renderGate)
        val reversedScores = candidates.mapIndexed { index, candidate ->
            candidate.productToken to (index + 1).toDouble()
        }.toMap()

        val result = select(
            passed(candidates),
            dlv2 = Result.success(CriticalRestocksDlv2Result.HomepageCached(reversedScores)),
        ) as Selected

        assertThat(result.products.map { it.productToken }).isEqualTo(candidates.reversed().map { it.productToken })
        assertThat(putCount).isEqualTo(0)
        assertThatMetric(CriticalRestocksRankingOutcomeMetric)
            .withLabels(RANKING_OUTCOME withValue RankingOutcome.DLV2_CACHED)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `fresh dlv2 scores write to the cache with the snapshot timestamp and configured ttl`() {
        val candidates = dueOrderedCandidates(THRESHOLDS.renderGate)
        val scores = candidates.associate { it.productToken to 0.5 }
        val snapshotAt = NOW.minusHours(4)
        val thresholdsWithCache = THRESHOLDS.copy(dlv2ScoreCacheTtlMinutes = 720)

        select(
            Result.success(
                CriticalRestocksPurchaseGateResult.Passed(
                    thresholds = thresholdsWithCache,
                    candidates = candidates,
                ),
            ),
            dueScoreGate = scored(computedAt = snapshotAt),
            dlv2 = Result.success(CriticalRestocksDlv2Result.Scored(scores)),
        )

        assertThat(putCount).isEqualTo(1)
        assertThat(lastPutComputedAt).isEqualTo(snapshotAt)
        assertThat(lastPutTtl).isEqualTo(Duration.ofMinutes(720))
    }

    @Test
    fun `fresh dlv2 scores pass a null ttl override when homepage caching is disabled`() {
        val candidates = dueOrderedCandidates(THRESHOLDS.renderGate)
        val scores = candidates.associate { it.productToken to 0.5 }

        select(
            passed(candidates),
            dlv2 = Result.success(CriticalRestocksDlv2Result.Scored(scores)),
        )

        assertThat(putCount).isEqualTo(1)
        assertThat(lastPutComputedAt).isEqualTo(NOW)
        assertThat(lastPutTtl).isNull()
    }

    private fun select(
        purchaseGate: Result<CriticalRestocksPurchaseGateResult>,
        request: CriticalRestocksRequest = REQUEST,
        posLink: Result<CriticalRestocksPosLink> = Result.success(CriticalRestocksPosLink.NOT_LINKED),
        dueScoreGate: Result<CriticalRestocksDueScoreGateResult> = scored(),
        forSale: Result<CriticalRestocksForSaleProducts>? = null,
        delisted: Result<CriticalRestocksDelistedProducts> = delisted(listOf()),
        cart: Result<CriticalRestocksCartProducts> = cartProducts(listOf()),
        dlv2: Result<CriticalRestocksDlv2Result> = Result.success(CriticalRestocksDlv2Result.NotUsed),
        homepageCacheLookup: Result<CriticalRestocksHomepageCacheLookup> = Result.success(NotUsed),
    ): CriticalRestocksSelection? {
        val passed = purchaseGate.getOrNull() as? CriticalRestocksPurchaseGateResult.Passed
        val allForSale = passed?.productTokens.orEmpty()
        val eligible = eligibleCandidatesProducer.produces(
            request = request,
            posLink = posLink,
            dueScoreGate = dueScoreGate,
            purchaseGate = purchaseGate,
            forSaleProducts = forSale ?: Result.success(CriticalRestocksForSaleProducts(allForSale)),
            delistedProducts = delisted,
            cartProducts = cart,
        )
        return producer.produces(
            eligibleCandidates = eligible,
            dlv2Result = dlv2,
            homepageCacheLookup = homepageCacheLookup,
        )
    }

    private fun scored(computedAt: DateTime = NOW): Result<CriticalRestocksDueScoreGateResult> = Result.success(
        CriticalRestocksDueScoreGateResult.Passed(
            request = REQUEST,
            thresholds = THRESHOLDS,
            computedAt = computedAt,
            candidateScores = mapOf(),
            candidateBrands = mapOf(),
        ),
    )

    private fun forSale(products: List<Token<PRODUCT>>): Result<CriticalRestocksForSaleProducts> =
        Result.success(CriticalRestocksForSaleProducts(products.toSet()))

    private fun delisted(products: List<Token<PRODUCT>>): Result<CriticalRestocksDelistedProducts> =
        Result.success(CriticalRestocksDelistedProducts(products.toSet()))

    private fun cartProducts(products: List<Token<PRODUCT>>): Result<CriticalRestocksCartProducts> =
        Result.success(CriticalRestocksCartProducts(products.toSet()))

    private fun candidate(
        productToken: Token<PRODUCT>,
        lastOrderedAt: DateTime = NOW.minusDays(10),
        dueFinal: Double = 0.2,
        brandToken: Token<BRAND> = Token.generate(),
    ): CriticalRestocksCandidate = CriticalRestocksCandidate(
        productToken = productToken,
        brandToken = brandToken,
        dueFinal = dueFinal,
        lastOrderedAt = lastOrderedAt,
    )

    private fun dueOrderedCandidates(count: Int): List<CriticalRestocksCandidate> =
        CriticalRestocksTestData.products(count).mapIndexed { index, token ->
            candidate(token, dueFinal = 0.3 - index * 0.01)
        }

    private fun passed(candidates: List<CriticalRestocksCandidate>): Result<CriticalRestocksPurchaseGateResult> =
        Result.success(
            CriticalRestocksPurchaseGateResult.Passed(
                thresholds = THRESHOLDS,
                candidates = candidates,
            ),
        )

    companion object {
        @JvmStatic
        fun rankingsWithoutFreshScores(): Stream<Named<() -> Result<CriticalRestocksDlv2Result>>> = Stream.of(
            Named.of("scores for none of the candidates") {
                Result.success(
                    CriticalRestocksDlv2Result.Scored(CriticalRestocksTestData.products(3).associateWith { 0.9 }),
                )
            },
            Named.of("missing request id") { Result.success(CriticalRestocksDlv2Result.MissingRequestId) },
            Named.of("failed dlv2 call or upstream input") { Result.failure(IllegalStateException("candidates")) },
        )
    }
}
