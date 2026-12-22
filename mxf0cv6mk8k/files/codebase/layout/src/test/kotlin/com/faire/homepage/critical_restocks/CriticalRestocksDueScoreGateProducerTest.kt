package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.homepage.critical_restocks.CriticalRestocksDueScoreGateResult.NotRequested
import com.faire.homepage.critical_restocks.CriticalRestocksDueScoreGateResult.Passed
import com.faire.homepage.critical_restocks.CriticalRestocksDueScoreGateResult.Suppressed
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.BELOW_GATE
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.DISABLED
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.NO_SCORES
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.SCORE_STALE
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.NOW
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.REQUEST
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.RETAILER_TOKEN
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.THRESHOLDS
import com.faire.layout.LayoutCriticalRestocksSettings.HOMEPAGE_CRITICAL_RESTOCKS_CONFIG
import com.faire.layout.LayoutCriticalRestocksSettings.HOMEPAGE_CRITICAL_RESTOCKS_ENABLED_261014
import com.faire.recommendations.data_providers.CrEarlyCandidates
import com.faire.recommendations.data_providers.CrEarlyCandidatesDynamoBackedDataProvider
import com.faire.recommendations.data_providers.CrEarlyProduct
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksDueScoreGateProducerTest {
    private val settings = mockk<Settings> {
        every { get(REQUEST.retailerSessionData, HOMEPAGE_CRITICAL_RESTOCKS_ENABLED_261014) } returns true
        every { get(HOMEPAGE_CRITICAL_RESTOCKS_CONFIG) } returns THRESHOLDS.toConfig()
    }
    private val crEarlyCandidatesProvider = mockk<CrEarlyCandidatesDynamoBackedDataProvider>()
    private val producer = CriticalRestocksDueScoreGateProducer(settings, TestClock(NOW), crEarlyCandidatesProvider)

    @Test
    fun `no request returns not_requested without reading scores`() {
        assertThat(producer.produces(null)).isEqualTo(NotRequested)
    }

    @Test
    fun `the toggle off returns disabled`() {
        every { settings.get(REQUEST.retailerSessionData, HOMEPAGE_CRITICAL_RESTOCKS_ENABLED_261014) } returns false

        assertThat(producer.produces(REQUEST)).isEqualTo(Suppressed(DISABLED))
    }

    @Test
    fun `a retailer with no early candidates returns no_scores`() {
        every { crEarlyCandidatesProvider.getCandidates(RETAILER_TOKEN) } returns CrEarlyCandidates.EMPTY

        assertThat(producer.produces(REQUEST)).isEqualTo(Suppressed(NO_SCORES))
    }

    @Test
    fun `a row with only computed_at and no products returns no_scores`() {
        every { crEarlyCandidatesProvider.getCandidates(RETAILER_TOKEN) } returns
            CrEarlyCandidates(products = mapOf(), brands = mapOf(), computedAt = NOW.minusHours(6))

        assertThat(producer.produces(REQUEST)).isEqualTo(Suppressed(NO_SCORES))
    }

    @Test
    fun `early products without computed_at return score_stale`() {
        stubEarly(
            CriticalRestocksTestData.products(THRESHOLDS.renderGate).associateWith { early(Token.generate(), 0.05) },
            computedAt = null,
        )

        assertThat(producer.produces(REQUEST)).isEqualTo(Suppressed(SCORE_STALE))
    }

    @Test
    fun `early products computed more than 72 hours ago return score_stale`() {
        stubEarly(
            CriticalRestocksTestData.products(THRESHOLDS.renderGate).associateWith { early(Token.generate(), 0.05) },
            computedAt = NOW.minusHours(73),
        )

        assertThat(producer.produces(REQUEST)).isEqualTo(Suppressed(SCORE_STALE))
    }

    @Test
    fun `early products computed exactly 72 hours ago pass`() {
        stubEarly(
            CriticalRestocksTestData.products(THRESHOLDS.renderGate).associateWith { early(Token.generate(), 0.05) },
            computedAt = NOW.minusHours(72),
        )

        assertThat(producer.produces(REQUEST)).isInstanceOf(Passed::class.java)
    }

    @Test
    fun `fewer than the render gate of early candidates returns below_gate unless uncapped`() {
        stubEarly(CriticalRestocksTestData.products(THRESHOLDS.renderGate - 1).associateWith { early(Token.generate(), 0.05) })

        assertThat(producer.produces(REQUEST)).isEqualTo(Suppressed(BELOW_GATE))
        assertThat(producer.produces(REQUEST.copy(uncapped = true))).isInstanceOf(Passed::class.java)
    }

    @Test
    fun `candidates carry their early due_final as the candidate score`() {
        val products = CriticalRestocksTestData.products(THRESHOLDS.renderGate)
        val dueFinals = products.indices.map { 0.05 + it * 0.01 }
        stubEarly(
            products.zip(dueFinals).associate { (product, dueFinal) -> product to early(Token.generate(), dueFinal) },
        )

        val passed = producer.produces(REQUEST) as Passed

        assertThat(passed.candidateScores).isEqualTo(products.zip(dueFinals).toMap())
    }

    @Test
    fun `candidates carry their brand`() {
        val brandA = Token.generate<BRAND>()
        val brandB = Token.generate<BRAND>()
        val products = CriticalRestocksTestData.products(THRESHOLDS.renderGate)
        val brands = products.indices.associate { products[it] to if (it < 2) brandA else brandB }
        stubEarly(brands.mapValues { (_, brand) -> early(brand, 0.05) })

        val passed = producer.produces(REQUEST) as Passed

        assertThat(passed.candidateBrands).isEqualTo(brands)
    }

    @Test
    fun `a brand whose best product is below the brand due floor is dropped from the candidates`() {
        val keptBrand = Token.generate<BRAND>()
        val droppedBrand = Token.generate<BRAND>()
        val kept = CriticalRestocksTestData.products(THRESHOLDS.renderGate)
        val dropped = CriticalRestocksTestData.products(THRESHOLDS.renderGate - 1)
        stubEarly(
            kept.associateWith { early(keptBrand, THRESHOLDS.brandDueFloor) } +
                dropped.associateWith { early(droppedBrand, 0.03) },
        )

        assertThat((producer.produces(REQUEST) as Passed).candidateScores.keys).isEqualTo(kept.toSet())
    }

    @Test
    fun `early candidates below the lookup cap are all kept`() {
        val products = CriticalRestocksTestData.products(THRESHOLDS.cap * 3)
        stubEarly(products.associateWith { early(Token.generate(), 0.05) })

        assertThat((producer.produces(REQUEST) as Passed).candidateScores.keys).isEqualTo(products.toSet())
    }

    @Test
    fun `more early candidates than ten times the cap are cut to the highest due_final`() {
        val lookupCap = THRESHOLDS.cap * 10
        val products = CriticalRestocksTestData.products(lookupCap + 5)
        stubEarly(
            products.mapIndexed { index, product -> product to early(Token.generate(), 0.05 + index * 0.0001) }.toMap(),
        )

        val passed = producer.produces(REQUEST) as Passed

        assertThat(passed.candidateScores).hasSize(lookupCap)
        assertThat(passed.candidateScores.keys).isEqualTo(products.takeLast(lookupCap).toSet())
    }

    @Test
    fun `an uncapped request is not cut by the lookup cap`() {
        val products = CriticalRestocksTestData.products(THRESHOLDS.cap * 10 + 5)
        stubEarly(products.associateWith { early(Token.generate(), 0.05) })

        val passed = producer.produces(REQUEST.copy(uncapped = true)) as Passed

        assertThat(passed.candidateScores.keys).isEqualTo(products.toSet())
    }

    @Test
    fun `the lookup cap follows the configured cap`() {
        every { settings.get(HOMEPAGE_CRITICAL_RESTOCKS_CONFIG) } returns THRESHOLDS.copy(cap = 4).toConfig()
        val products = CriticalRestocksTestData.products(60)
        stubEarly(
            products.mapIndexed { index, product -> product to early(Token.generate(), 0.05 + index * 0.001) }.toMap(),
        )

        val passed = producer.produces(REQUEST) as Passed

        assertThat(passed.candidateScores.keys).isEqualTo(products.takeLast(40).toSet())
    }

    private fun early(brand: Token<BRAND>, dueFinal: Double): CrEarlyProduct =
        CrEarlyProduct(brand, dueFinal)

    private fun stubEarly(
        products: Map<Token<PRODUCT>, CrEarlyProduct>,
        computedAt: DateTime? = NOW.minusHours(6),
    ) {
        every { crEarlyCandidatesProvider.getCandidates(RETAILER_TOKEN) } returns
            CrEarlyCandidates(products = products, brands = mapOf(), computedAt = computedAt)
    }
}
