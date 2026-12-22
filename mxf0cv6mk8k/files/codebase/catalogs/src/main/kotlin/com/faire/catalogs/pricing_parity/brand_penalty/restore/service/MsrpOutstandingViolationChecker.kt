package com.faire.catalogs.pricing_parity.brand_penalty.restore.service

import com.faire.catalogs.pricing_parity.enforcement.service.MsrpDownrankEligibilityFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpOutstandingViolationChecker @Inject constructor(
    private val transactor: Transactor,
    private val downrankEligibilityFetcher: MsrpDownrankEligibilityFetcher,
    private val clock: Clock,
) : OutstandingViolationChecker {
    override fun findOutstanding(brandToken: Token<BRAND>): List<OutstandingViolation> {
        val downrankedProductTokens = transactor.callPrimaryReadOnly { session ->
            downrankEligibilityFetcher.findDownrankEligibleProductTokensByBrand(
                session = session,
                brandToken = brandToken,
                now = clock.currentDateTime(),
            )
        }
        return downrankedProductTokens
            .sortedBy { it.id }
            .map { OutstandingViolation(type = OutstandingViolationType.MSRP_PRODUCT_DOWNRANK, productToken = it) }
    }
}
