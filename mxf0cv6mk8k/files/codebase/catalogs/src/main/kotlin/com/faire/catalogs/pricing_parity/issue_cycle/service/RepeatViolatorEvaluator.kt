package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.settings.RepeatViolatorSettings.REPEAT_VIOLATOR_STRIKES_COUNT_FROM
import com.faire.common.mapToSet
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private data class StrikeRule(val threshold: Int, val countedPrograms: Set<PricingProgram>)

private val REPEAT_VIOLATOR_RULES: Map<PricingProgram, StrikeRule> = mapOf(
    WSP_ENFORCEMENT to StrikeRule(threshold = 3, countedPrograms = setOf(WSP_ENFORCEMENT)),
    MSRP_ENFORCEMENT to StrikeRule(threshold = 5, countedPrograms = setOf(MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT)),
)

internal data class RepeatViolatorVerdict(
    val programs: Set<PricingProgram>,
    val countedCycles: List<BrandPricingIssueCycle>,
)

/** The strikes counted toward one program's repeat-violator rule. */
internal data class RepeatViolatorStrikes(
    val program: PricingProgram,
    val threshold: Int,
    val countedPrograms: Set<PricingProgram>,
    val countsFrom: DateTime,
    val strikes: List<BrandPricingIssueCycle>,
) {
    val isRepeatViolator: Boolean
        get() = strikes.size >= threshold

    val currentCountSince: DateTime
        get() = strikes.mapNotNull { it.windowEnd }.minOrNull() ?: countsFrom
}

/**
 * Repeat-violator rule from the Pricing Cooldown and Repeat Violator Requirements: 3 WSP or 5 MSRP enforcement
 * strikes since the last 12 months without a strike in that rule (see [BrandPricingIssueHistory.violationsFor]).
 * Amazon enforcement strikes count toward the MSRP threshold, so they also break an MSRP gap, and the verdict reports
 * them as MSRP. A strike is a closed cycle with `countAsViolation`, which
 * already means more than 20% of the reviewed catalog violated and leaves out non-egregious remediation. Strikes
 * that closed before [REPEAT_VIOLATOR_STRIKES_COUNT_FROM] are not counted.
 */
@Singleton
internal class RepeatViolatorEvaluator @Inject constructor(
    private val settings: Settings,
) {
    /** One entry per rule, WSP first, whether or not the brand reached its threshold. */
    fun countStrikes(history: BrandPricingIssueHistory, now: DateTime): List<RepeatViolatorStrikes> {
        val strikesCountFrom = DateTime(settings.get(REPEAT_VIOLATOR_STRIKES_COUNT_FROM))
        return REPEAT_VIOLATOR_RULES.map { (program, rule) ->
            RepeatViolatorStrikes(
                program = program,
                threshold = rule.threshold,
                countedPrograms = rule.countedPrograms,
                countsFrom = strikesCountFrom,
                strikes = history.violationsFor(rule.countedPrograms, now)
                    .filter { it.closedAtOrAfter(strikesCountFrom) },
            )
        }
    }

    fun evaluate(history: BrandPricingIssueHistory, now: DateTime): RepeatViolatorVerdict? {
        val reached = countStrikes(history, now).filter { it.isRepeatViolator }
        if (reached.isEmpty()) return null

        return RepeatViolatorVerdict(
            programs = reached.mapToSet { it.program },
            countedCycles = reached.flatMap { it.strikes }.sortedBy { it.windowEnd },
        )
    }

    private fun BrandPricingIssueCycle.closedAtOrAfter(cutoff: DateTime): Boolean =
        windowEnd?.isBefore(cutoff) == false
}
