package com.faire.catalogs.pricing_parity.downrank.service

import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankScores
import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankSignal
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpDownrankEligibilityFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Feeds egregious post-deadline MSRP violations from [MsrpDownrankEligibilityFetcher] into the
 * pricing downrank sync pipeline with score [PricingDownrankScores.EGREGIOUS_MSRP_SCORE] (`99`).
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class EgregiousMsrpDownrankSignalSource @Inject constructor(
    private val eligibilityFetcher: MsrpDownrankEligibilityFetcher,
) : PricingDownrankSignalSource {
    override val signal: PricingDownrankSignal = PricingDownrankSignal.EGREGIOUS_MSRP

    override fun fetchFlaggedProducts(
        session: ReadSession,
        now: DateTime,
        brandTokens: Set<Token<BRAND>>?,
    ): List<PricingDownrankSignalCandidate> {
        return eligibilityFetcher.findDownrankEligibleProducts(
            session = session,
            now = now,
            brandTokens = brandTokens,
        ).map { eligible ->
            PricingDownrankSignalCandidate(
                productToken = eligible.productToken,
                brandToken = eligible.brandToken,
                score = PricingDownrankScores.EGREGIOUS_MSRP_SCORE,
            )
        }
    }
}
