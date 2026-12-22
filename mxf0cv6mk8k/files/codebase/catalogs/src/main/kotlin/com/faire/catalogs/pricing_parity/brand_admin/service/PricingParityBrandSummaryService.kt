package com.faire.catalogs.pricing_parity.brand_admin.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandCycleAppealsLoader
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueHistory
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssuesCycleService
import com.faire.catalogs.pricing_parity.issue_cycle.service.RepeatViolatorEvaluator
import com.faire.catalogs.pricing_parity.issue_cycle.service.RepeatViolatorStrikes
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.admin.GetPricingParityBrandSummaryResponse
import com.faire.proto.pricing_parity.admin.StrikeRule
import com.faire.proto.pricing_parity.admin.StrikeSummary
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.Days

/**
 * The admin tab's pricing parity summary for one brand: its open cycle, what blocks a new cycle
 * ([EnforcementBlockResolver]) and its repeat-violator strikes ([RepeatViolatorEvaluator]).
 *
 * The brand's appeals are loaded once, by [BrandCycleAppealsLoader] in its own primary read-only transaction; cycles and
 * cooldowns are then read in one primary read-only transaction with no RPC, and the repeat-violator setting after it.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class PricingParityBrandSummaryService @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val cycleService: BrandPricingIssuesCycleService,
    private val cooldownService: BrandPricingIssueCooldownService,
    private val repeatViolatorEvaluator: RepeatViolatorEvaluator,
    private val appealsLoader: BrandCycleAppealsLoader,
) {
    fun getSummary(brandToken: Token<BRAND>): GetPricingParityBrandSummaryResponse {
        val now = clock.currentDateTime()
        val appeals = appealsLoader.load(brandToken)
        val (summary, history) = transactor.callPrimaryReadOnly { session ->
            val history = cycleService.getHistory(session, brandToken)
            val summary = GetPricingParityBrandSummaryResponse(
                openCycle = history.current?.let { openCycle ->
                    val dbCycle = BrandPricingIssueCycleQueries.findByToken(session, openCycle.token)
                    PricingIssueCycleBuilder.build(session, dbCycle, appeals, now)
                },
                blocks = EnforcementBlockResolver.resolve(
                    history = history,
                    cooldowns = cooldownService.loadCooldowns(session, brandToken, now),
                    now = now,
                ),
                unlinkedAppeals = appeals.unlinkedAppeals.map { it.toAdminProto() },
            )
            summary to history
        }
        return summary.copy(
            strikes = repeatViolatorEvaluator.countStrikes(history, now).map { it.toProto(history, now) },
        )
    }

    private fun RepeatViolatorStrikes.toProto(history: BrandPricingIssueHistory, now: DateTime): StrikeSummary =
        StrikeSummary(
            program = program.toAdminProto(),
            strikeCount = strikes.size.toLong(),
            rule = StrikeRule(
                threshold = threshold.toLong(),
                countedPrograms = countedPrograms.sorted().map { it.toAdminProto() },
                lookbackDays = Days.daysBetween(history.violationResetGapStart(now), now).days.toLong(),
                countsFrom = countsFrom.millis,
                currentCountSince = currentCountSince.millis,
            ),
            strikeCycleTokens = strikes.sortedByDescending { it.windowEnd }.map { it.token.id },
        )
}
