package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.persistence.pricing_parity.deadline_extension.entities.DbBrandPricingIssueDeadlineExtension
import com.faire.catalogs.persistence.pricing_parity.deadline_extension.queries.BrandPricingIssueDeadlineExtensionQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.pricing_parity.banners.service.EgregiousPricingAlertBannerEventPublisher
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineResolver
import com.faire.catalogs.pricing_parity.issue_cycle.service.PricingEnforcementDeadlineChangeDecision.Change
import com.faire.catalogs.pricing_parity.issue_cycle.service.PricingEnforcementDeadlineChangeDecision.Rejected
import com.faire.catalogs.pricing_parity.issue_cycle.service.PricingEnforcementDeadlineChangeDecision.Unchanged
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_DEADLINE_EXTENSIONS_ENABLED_261019
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.USER
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.DateTimeZone

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

private const val DEADLINE_EXTENSIONS_DISABLED_MESSAGE = "Deadline changes are turned off"
private const val STORED_DEADLINES_DISABLED_MESSAGE =
    "Deadline changes are off until stored enforcement deadlines are enabled"
private const val NO_OPEN_CYCLE_MESSAGE = "The brand has no open MSRP or Amazon enforcement cycle"
private const val NO_DEADLINE_MESSAGE = "The brand's enforcement deadline isn't set yet"

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class PricingEnforcementDeadlineService @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val deadlineResolver: MsrpEnforcementDeadlineResolver,
    private val bannerEventPublisher: EgregiousPricingAlertBannerEventPublisher,
    private val cooldownService: BrandPricingIssueCooldownService,
    private val settings: Settings,
) {
    fun extendDeadline(
        brandToken: Token<BRAND>,
        newDeadlineAt: DateTime,
        reason: String,
        actorUserToken: Token<USER>,
    ) {
        if (!settings.get(MSRP_ENFORCEMENT_DEADLINE_EXTENSIONS_ENABLED_261019)) {
            throw badRequest(DEADLINE_EXTENSIONS_DISABLED_MESSAGE)
        }
        if (!deadlineResolver.isStoredDeadlineReadEnabled()) {
            throw badRequest(STORED_DEADLINES_DISABLED_MESSAGE)
        }
        val requestedDeadlineAt = newDeadlineAt.withMillisOfSecond(0)

        val change = transactor.callPrimary { session ->
            changeDeadline(
                session = session,
                brandToken = brandToken,
                requestedDeadlineAt = requestedDeadlineAt,
                reason = reason,
                actorUserToken = actorUserToken,
            )
        } ?: return

        bannerEventPublisher.maybePublishShow(brandToken)
        logger.info(
            "pricing_enforcement_deadline_changed",
            CustomLogDetails.metadata(
                "brandToken" to brandToken.id,
                "cycleToken" to change.cycleToken.id,
                "program" to change.program.name,
                "previousDeadlineAt" to change.previousDeadlineAt.toString(),
                "newDeadlineAt" to change.newDeadlineAt.toString(),
                "direction" to if (change.newDeadlineAt.isAfter(change.previousDeadlineAt)) {
                    "extend"
                } else {
                    "shorten"
                },
                "reason" to reason,
                "actorUserToken" to actorUserToken.id,
            ),
        )
    }

    private fun changeDeadline(
        session: WriteSession,
        brandToken: Token<BRAND>,
        requestedDeadlineAt: DateTime,
        reason: String,
        actorUserToken: Token<USER>,
    ): AppliedDeadlineChange? {
        val dbCycle = BrandPricingIssueCycleQueries.findOpenByBrandToken(session, brandToken)
            ?.takeIf { it.program.hasActionDeadline() }
            ?: throw notFound(entityToken = brandToken, message = NO_OPEN_CYCLE_MESSAGE)
        val currentDeadlineAt = deadlineResolver.deadlineFor(session, brandToken)?.deadlineAt
            ?: throw badRequest(NO_DEADLINE_MESSAGE)
        val originalDeadlineAt = BrandPricingIssueDeadlineExtensionQueries.findOldestByCycleToken(
            session = session,
            cycleToken = dbCycle.token,
        )?.previousDeadlineAt ?: currentDeadlineAt

        val decision = PricingEnforcementDeadlineChangeCalculator.decide(
            now = clock.currentDateTime(),
            currentDeadlineAt = currentDeadlineAt,
            originalDeadlineAt = originalDeadlineAt,
            requestedDeadlineAt = requestedDeadlineAt,
        )
        return when (decision) {
            Unchanged -> null
            is Rejected -> throw badRequest(decision.message)
            is Change -> {
                dbCycle.actionDeadlineAt = decision.newDeadlineAt
                dbCycle.metadata.cooldownBlockExpiresAt?.let { blockExpiresAt ->
                    cooldownService.moveOpenCycleBlock(
                        session = session,
                        brandToken = brandToken,
                        from = blockExpiresAt,
                        to = decision.newDeadlineAt,
                    )
                    dbCycle.metadata = dbCycle.metadata.copy(cooldownBlockExpiresAt = decision.newDeadlineAt)
                }
                session.update(dbCycle)
                requireEffectiveDeadline(session, brandToken, decision.newDeadlineAt)
                DbBrandPricingIssueDeadlineExtension.Factory.create(
                    session = session,
                    brandToken = brandToken,
                    cycleToken = dbCycle.token,
                    program = dbCycle.program,
                    previousDeadlineAt = decision.previousDeadlineAt,
                    newDeadlineAt = decision.newDeadlineAt,
                    reason = reason,
                    grantedByUserToken = actorUserToken,
                )
                AppliedDeadlineChange(
                    cycleToken = dbCycle.token,
                    program = dbCycle.program,
                    previousDeadlineAt = decision.previousDeadlineAt,
                    newDeadlineAt = decision.newDeadlineAt,
                )
            }
        }
    }

    private fun requireEffectiveDeadline(
        session: WriteSession,
        brandToken: Token<BRAND>,
        newDeadlineAt: DateTime,
    ) {
        val effectiveDeadlineAt = deadlineResolver.deadlineFor(session, brandToken)?.deadlineAt ?: return
        if (!effectiveDeadlineAt.isEqual(newDeadlineAt)) {
            throw badRequest(
                "The brand's open issues aren't due until ${effectiveDeadlineAt.withZone(DateTimeZone.UTC)}, " +
                    "so the deadline can't be earlier than that",
            )
        }
    }
}

private data class AppliedDeadlineChange(
    val cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
    val program: PricingProgram,
    val previousDeadlineAt: DateTime,
    val newDeadlineAt: DateTime,
)
