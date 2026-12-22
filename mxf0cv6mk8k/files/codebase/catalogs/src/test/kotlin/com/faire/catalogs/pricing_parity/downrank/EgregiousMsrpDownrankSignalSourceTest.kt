package com.faire.catalogs.pricing_parity.downrank

import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankSignal
import com.faire.catalogs.pricing_parity.downrank.service.EgregiousMsrpDownrankSignalSource
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankSignalCandidate
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpDownrankEligibilityFetcher
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpDownrankEligibilityFetcher.DownrankEligibleProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class EgregiousMsrpDownrankSignalSourceTest {
    private val session = mockk<ReadSession>()
    private val eligibilityFetcher = mockk<MsrpDownrankEligibilityFetcher>()
    private val source = EgregiousMsrpDownrankSignalSource(eligibilityFetcher)
    private val evaluationTime = DateTime.parse("2026-12-14T21:00:00Z")

    @Test
    fun `maps scoped eligible products to the egregious MSRP score`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        val brandScope = setOf(brand)
        every {
            eligibilityFetcher.findDownrankEligibleProducts(session, evaluationTime, brandScope)
        } returns setOf(DownrankEligibleProduct(productToken = product, brandToken = brand))

        assertThat(source.signal).isEqualTo(PricingDownrankSignal.EGREGIOUS_MSRP)
        assertThat(source.fetchFlaggedProducts(session, evaluationTime, brandScope))
            .containsExactly(PricingDownrankSignalCandidate(productToken = product, brandToken = brand, score = 99L))
    }

    @Test
    fun `preserves the distinction between all brands and an empty brand scope`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        every {
            eligibilityFetcher.findDownrankEligibleProducts(session, evaluationTime, null)
        } returns setOf(DownrankEligibleProduct(productToken = product, brandToken = brand))
        every {
            eligibilityFetcher.findDownrankEligibleProducts(session, evaluationTime, setOf())
        } returns setOf()

        assertThat(source.fetchFlaggedProducts(session, evaluationTime))
            .containsExactly(PricingDownrankSignalCandidate(productToken = product, brandToken = brand, score = 99L))
        assertThat(source.fetchFlaggedProducts(session, evaluationTime, setOf())).isEmpty()
    }
}
