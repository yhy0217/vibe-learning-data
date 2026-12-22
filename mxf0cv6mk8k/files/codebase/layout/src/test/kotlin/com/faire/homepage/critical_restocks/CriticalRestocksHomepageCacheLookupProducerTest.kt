package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.critical_restocks.CriticalRestocksEligibleCandidates.Eligible
import com.faire.homepage.critical_restocks.CriticalRestocksEligibleCandidates.NotRequested
import com.faire.homepage.critical_restocks.CriticalRestocksEligibleCandidates.Suppressed
import com.faire.homepage.critical_restocks.CriticalRestocksHomepageCacheLookup.Hit
import com.faire.homepage.critical_restocks.CriticalRestocksHomepageCacheLookup.Miss
import com.faire.homepage.critical_restocks.CriticalRestocksHomepageCacheLookup.NotUsed
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.BELOW_GATE
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.POS_LINKED
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.NOW
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.REQUEST
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.RETAILER_TOKEN
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.THRESHOLDS
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksStage
import com.faire.layout.LayoutCriticalRestocksSettings.HOMEPAGE_CRITICAL_RESTOCKS_DLV2_RANKING_261201
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksHomepageCacheLookupProducerTest {
    private val settings = mockk<Settings> {
        every { get(REQUEST.retailerSessionData, HOMEPAGE_CRITICAL_RESTOCKS_DLV2_RANKING_261201) } returns true
    }
    private val scoresCache = mockk<CriticalRestocksDlv2ScoresCache>()
    private val producer = CriticalRestocksHomepageCacheLookupProducer(settings, scoresCache)

    @Test
    fun `ineligible requests return NotUsed without touching settings or redis`() {
        assertThat(producer.produces(NotRequested)).isEqualTo(NotUsed)
        assertThat(producer.produces(Suppressed(REQUEST, POS_LINKED, CriticalRestocksStage.POS_LINK))).isEqualTo(NotUsed)
        assertThat(producer.produces(Suppressed(REQUEST, BELOW_GATE, CriticalRestocksStage.ORDERABILITY))).isEqualTo(NotUsed)

        verify(exactly = 0) { settings.get(REQUEST.retailerSessionData, HOMEPAGE_CRITICAL_RESTOCKS_DLV2_RANKING_261201) }
        verify(exactly = 0) { scoresCache.get(any(), any()) }
    }

    @Test
    fun `toggle off returns NotUsed without reading redis`() {
        every { settings.get(REQUEST.retailerSessionData, HOMEPAGE_CRITICAL_RESTOCKS_DLV2_RANKING_261201) } returns false

        assertThat(producer.produces(eligible(CriticalRestocksTestData.products(7)))).isEqualTo(NotUsed)
        verify(exactly = 0) { scoresCache.get(any(), any()) }
    }

    @Test
    fun `ttl zero returns Miss carrying stored scores without serving a Hit`() {
        val products = CriticalRestocksTestData.products(7)
        val cached = products.associateWith { 0.8 }
        every { scoresCache.get(RETAILER_TOKEN, NOW) } returns cached

        assertThat(producer.produces(eligible(products, ttlMinutes = 0))).isEqualTo(Miss(cached))
    }

    @Test
    fun `cached scores covering all eligible candidates return Hit`() {
        val products = CriticalRestocksTestData.products(7)
        val cached = products.associateWith { 0.8 }
        every { scoresCache.get(RETAILER_TOKEN, NOW) } returns cached

        assertThat(producer.produces(eligible(products, ttlMinutes = 720))).isEqualTo(Hit(cached))
    }

    @Test
    fun `missing cached scores return Miss without stored scores`() {
        val products = CriticalRestocksTestData.products(7)
        every { scoresCache.get(RETAILER_TOKEN, NOW) } returns null

        assertThat(producer.produces(eligible(products, ttlMinutes = 720))).isEqualTo(Miss())
    }

    @Test
    fun `partial cached scores return Miss carrying the stored scores`() {
        val products = CriticalRestocksTestData.products(7)
        val partial = mapOf(products.first() to 0.8)
        every { scoresCache.get(RETAILER_TOKEN, NOW) } returns partial

        assertThat(producer.produces(eligible(products, ttlMinutes = 720))).isEqualTo(Miss(partial))
    }

    @Test
    fun `scores are read for the snapshot the request was computed from`() {
        val products = CriticalRestocksTestData.products(7)
        val snapshot = NOW.minusMinutes(5)
        every { scoresCache.get(RETAILER_TOKEN, snapshot) } returns null

        assertThat(producer.produces(eligible(products, ttlMinutes = 720, dueScoresComputedAt = snapshot)))
            .isEqualTo(Miss())
        verify { scoresCache.get(RETAILER_TOKEN, snapshot) }
    }

    private fun eligible(
        products: List<Token<PRODUCT>>,
        ttlMinutes: Int = 720,
        dueScoresComputedAt: DateTime = NOW,
    ): Eligible = Eligible(
        request = REQUEST,
        thresholds = THRESHOLDS.copy(dlv2ScoreCacheTtlMinutes = ttlMinutes),
        dueScoresComputedAt = dueScoresComputedAt,
        candidates = products.mapIndexed { index, token ->
            CriticalRestocksCandidate(
                productToken = token,
                brandToken = Token.generate<BRAND>(),
                dueFinal = 0.5 - index * 0.01,
                lastOrderedAt = NOW.minusDays(10),
            )
        },
    )
}
