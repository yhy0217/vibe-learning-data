package com.faire.catalogs.pricing_parity.enforcement.service
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_APPEAL_DECISION_EMAIL_LOOKBACK_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_APPEALS_PER_RUN = 10_000

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementAppealDecisionBrandsFetcher @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val clock: Clock,
) {

    fun loadBrandTokens(): List<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            val decidedAfter = clock.currentDateTime()
                .minusDays(settings.get(MSRP_APPEAL_DECISION_EMAIL_LOOKBACK_DAYS).toInt())
            MsrpViolationAppealQueries.findDecidedWithoutEmailSent(
                session = session,
                decidedAfter = decidedAfter,
                limit = MAX_APPEALS_PER_RUN,
            ).map { it.brandToken }.distinct()
        }
    }
}
