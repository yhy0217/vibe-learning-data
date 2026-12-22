package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.critical_restocks.CriticalRestocksDueScoreGateResult.Passed
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.NOW
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.REQUEST
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.RETAILER_TOKEN
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.THRESHOLDS
import com.faire.layout.LayoutCriticalRestocksSettings.HOMEPAGE_CRITICAL_RESTOCKS_DLV2_RANKING_261201
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksCachedDlv2ScoresProducerTest {
    private val products = CriticalRestocksTestData.products(3)
    private val scores = products.associateWith { 0.5 }
    private val passedGate = Result.success<CriticalRestocksDueScoreGateResult>(
        Passed(
            request = REQUEST,
            thresholds = THRESHOLDS,
            computedAt = NOW,
            candidateScores = products.associateWith { 0.3 },
            candidateBrands = products.associateWith { Token.generate<BRAND>() },
        ),
    )
    private val settings = mockk<Settings> {
        every { get(REQUEST.retailerSessionData, HOMEPAGE_CRITICAL_RESTOCKS_DLV2_RANKING_261201) } returns true
    }
    private val scoresCache = mockk<CriticalRestocksDlv2ScoresCache> {
        every { get(RETAILER_TOKEN, NOW) } returns scores
    }
    private val producer = CriticalRestocksCachedDlv2ScoresProducer(settings, scoresCache)

    @Test
    fun `the scores the homepage stored for the retailer are found`() {
        assertThat(producer.produces(REQUEST, passedGate)).isEqualTo(CriticalRestocksCachedDlv2Scores.Found(scores))
    }

    @Test
    fun `no stored scores are missing`() {
        every { scoresCache.get(RETAILER_TOKEN, NOW) } returns null

        assertThat(producer.produces(REQUEST, passedGate)).isEqualTo(CriticalRestocksCachedDlv2Scores.Missing)
    }

    @Test
    fun `nothing is looked up without a request or a passed gate`() {
        val suppressed = Result.success<CriticalRestocksDueScoreGateResult>(
            CriticalRestocksDueScoreGateResult.Suppressed(CriticalRestocksSelection.SuppressReason.NO_SCORES),
        )

        assertThat(producer.produces(null, passedGate)).isEqualTo(CriticalRestocksCachedDlv2Scores.NotLookedUp)
        assertThat(producer.produces(REQUEST, suppressed)).isEqualTo(CriticalRestocksCachedDlv2Scores.NotLookedUp)
        assertThat(producer.produces(REQUEST, Result.failure(IllegalStateException("dynamo"))))
            .isEqualTo(CriticalRestocksCachedDlv2Scores.NotLookedUp)
    }

    @Test
    fun `nothing is looked up with dlv2 ranking off`() {
        every { settings.get(REQUEST.retailerSessionData, HOMEPAGE_CRITICAL_RESTOCKS_DLV2_RANKING_261201) } returns false
        assertThat(producer.produces(REQUEST, passedGate)).isEqualTo(CriticalRestocksCachedDlv2Scores.NotLookedUp)
    }

    @Test
    fun `a failed cache read propagates so the feed can fall back`() {
        every { scoresCache.get(RETAILER_TOKEN, NOW) } throws IllegalStateException("redis")

        assertThatThrownBy { producer.produces(REQUEST, passedGate) }.isInstanceOf(IllegalStateException::class.java)
    }
}
