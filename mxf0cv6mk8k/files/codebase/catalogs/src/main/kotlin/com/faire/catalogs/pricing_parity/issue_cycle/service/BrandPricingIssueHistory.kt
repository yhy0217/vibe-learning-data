package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import org.joda.time.DateTime

private const val ENFORCEMENT_COOLDOWN_DAYS = 90
private const val NON_ENFORCEMENT_COOLDOWN_DAYS = 30
private const val VIOLATION_RESET_GAP_MONTHS = 12

/**
 * In-memory cycle history for eligibility, cooldown, and strike counts.
 * Empty history is valid: every program is eligible. Time is a method
 * parameter so callers can unit-test without a clock or session.
 */
internal data class BrandPricingIssueHistory(
    val current: BrandPricingIssueCycle?,
    val past: List<BrandPricingIssueCycle>,
) {
    fun getCurrentProgram(): PricingProgram? = current?.program

    fun isEligibleFor(program: PricingProgram, now: DateTime): Boolean {
        if (current != null) return false

        val expiresAt = cooldownExpiresAt(program) ?: return true

        return !now.isBefore(expiresAt)
    }

    fun violationResetGapStart(gapEnd: DateTime): DateTime = gapEnd.minusMonths(VIOLATION_RESET_GAP_MONTHS)

    /**
     * Violations in [programs] since the last gap of [VIOLATION_RESET_GAP_MONTHS] or more with none of them. The time
     * from the latest violation to [now] counts as a gap, so a brand with no violation in that long has none.
     */
    fun violationsFor(programs: Set<PricingProgram>, now: DateTime): List<BrandPricingIssueCycle> {
        val violations = past.filter { it.program in programs && it.countAsViolation && it.windowEnd != null }
        var countsFrom = now
        for (windowEnd in violations.mapNotNull { it.windowEnd }.sortedDescending()) {
            if (!windowEnd.isAfter(violationResetGapStart(countsFrom))) break
            countsFrom = windowEnd
        }
        return violations.filter { it.windowEnd?.isBefore(countsFrom) == false }
    }

    fun blockedPrograms(now: DateTime): Set<PricingProgram> {
        if (current != null) {
            return PricingProgram.entries.toSet()
        }

        return PricingProgram.entries.filterNotTo(mutableSetOf()) { isEligibleFor(it, now) }
    }

    fun cooldownExpirations(now: DateTime): Map<PricingProgram, DateTime> {
        if (current != null) {
            return mapOf()
        }

        return buildMap {
            for (program in PricingProgram.entries) {
                val expiresAt = cooldownExpiresAt(program) ?: continue
                if (now.isBefore(expiresAt)) {
                    put(program, expiresAt)
                }
            }
        }
    }

    /** The most recently stamped closed cycle whose cooldown for [program] ends at [expiresAt]. */
    fun cooldownOriginFor(program: PricingProgram, expiresAt: DateTime): BrandPricingIssueCycle? = past
        .mapNotNull { cycle -> cycle.cooldownStartsAt?.let { cycle to it } }
        .filter { (cycle, startsAt) -> startsAt.plusDays(cooldownDays(cycle, program)).isEqual(expiresAt) }
        .maxByOrNull { (_, startsAt) -> startsAt }
        ?.first

    private fun cooldownExpiresAt(program: PricingProgram): DateTime? {
        val (originCycle, origin) = latestStampedOrigin() ?: return null
        return origin.plusDays(cooldownDays(originCycle, program))
    }

    private fun latestStampedOrigin(): Pair<BrandPricingIssueCycle, DateTime>? {
        return past.asSequence()
            .mapNotNull { cycle ->
                val cooldownStartsAt = cycle.cooldownStartsAt ?: return@mapNotNull null
                cycle to cooldownStartsAt
            }
            .maxByOrNull { it.second }
    }

    private fun cooldownDays(closedCycle: BrandPricingIssueCycle, requested: PricingProgram): Int =
        if (closedCycle.isEnforcement() && requested.isEnforcement()) {
            ENFORCEMENT_COOLDOWN_DAYS
        } else {
            NON_ENFORCEMENT_COOLDOWN_DAYS
        }

    companion object {
        fun from(cycles: List<BrandPricingIssueCycle>): BrandPricingIssueHistory {
            val (openCycles, past) = cycles.partition { it.isOpen() }
            return BrandPricingIssueHistory(
                current = openCycles.singleOrNull(),
                past = past,
            )
        }
    }
}
