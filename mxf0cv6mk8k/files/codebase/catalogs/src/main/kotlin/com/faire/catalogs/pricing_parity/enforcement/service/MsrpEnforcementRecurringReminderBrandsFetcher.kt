package com.faire.catalogs.pricing_parity.enforcement.service
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_RECURRING_REMINDER_ENABLED
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_RECURRING_REMINDER_FRESHNESS_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementRecurringReminderBrandsFetcher @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val clock: Clock,
    private val msrpEmailSendTrackingService: MsrpEmailSendTrackingService,
    private val downrankEligibilityFetcher: MsrpDownrankEligibilityFetcher,
) {

    fun loadBrandTokens(): Set<Token<BRAND>> {
        if (!settings.get(MSRP_RECURRING_REMINDER_ENABLED)) {
            return setOf()
        }
        val freshnessDays = settings.get(MSRP_RECURRING_REMINDER_FRESHNESS_DAYS).toInt()

        val enforcementEnabled = transactor.callReplicaReadOnly { session ->
            val downrankedBrands = downrankEligibilityFetcher.findBrandTokensWithDownrankEligibleProducts(
                session = session,
                now = clock.currentDateTime(),
            )
            MsrpEnforcementEligibilityResolver.filterEnforcementEnabledBrands(
                settings = settings,
                brandTokens = downrankedBrands,
            )
        }
        val notRecentlyReminded = MsrpEnforcementEligibilityResolver.excludeBrandsSentWithinDays(
            clock = clock,
            msrpEmailSendTrackingService = msrpEmailSendTrackingService,
            brandTokens = enforcementEnabled,
            emailType = MsrpEmailType.ENFORCEMENT_RECURRING_REMINDER,
            days = freshnessDays,
        )
        return transactor.callReplicaReadOnly { session ->
            val withoutRecentAppealDecisionEmail =
                MsrpEnforcementEligibilityResolver.excludeBrandsWithRecentAppealDecisionEmail(
                    session = session,
                    clock = clock,
                    brandTokens = notRecentlyReminded,
                    days = freshnessDays,
                )
            MsrpEnforcementEligibilityResolver.excludeBrandsWithOpenAppeal(
                session = session,
                brandTokens = withoutRecentAppealDecisionEmail,
            )
        }
    }
}
