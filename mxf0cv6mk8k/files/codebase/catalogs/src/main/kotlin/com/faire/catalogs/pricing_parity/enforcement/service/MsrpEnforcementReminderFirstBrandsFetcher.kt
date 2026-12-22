package com.faire.catalogs.pricing_parity.enforcement.service
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEligibilityResolver.deadlinesDueOnDay
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEligibilityResolver.keepBrandsInCurrentOutreachRound
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_REMINDER_FIRST_DAYS_BEFORE_DEADLINE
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
internal class MsrpEnforcementReminderFirstBrandsFetcher @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val clock: Clock,
    private val msrpEmailSendTrackingService: MsrpEmailSendTrackingService,
    private val deadlineResolver: MsrpEnforcementDeadlineResolver,
) {

    fun loadBrandTokens(): Set<Token<BRAND>> {
        val deadlinesByBrandToken = transactor.callReplicaReadOnly { session ->
            deadlineResolver.deadlinesByBrandToken(
                session = session,
                brandTokens = MsrpEnforcementEligibilityResolver.enforcementEnabledBrandsWithPendingIssuesInRound(
                    session = session,
                    settings = settings,
                    clock = clock,
                    deadlineResolver = deadlineResolver,
                ),
            )
        }
        val dueForReminder = keepBrandsInCurrentOutreachRound(
            settings = settings,
            clock = clock,
            msrpEmailSendTrackingService = msrpEmailSendTrackingService,
            deadlinesByBrandToken = deadlinesDueOnDay(
                clock = clock,
                deadlinesByBrandToken = deadlinesByBrandToken,
                daysBeforeDeadline = settings.get(EGREGIOUS_REMINDER_FIRST_DAYS_BEFORE_DEADLINE).toInt(),
            ),
        )
        return MsrpEnforcementEligibilityResolver.excludeBrandsSentInRound(
            settings = settings,
            clock = clock,
            msrpEmailSendTrackingService = msrpEmailSendTrackingService,
            deadlinesByBrandToken = dueForReminder,
            emailType = MsrpEmailType.ENFORCEMENT_REMINDER_FIRST,
        )
    }
}
