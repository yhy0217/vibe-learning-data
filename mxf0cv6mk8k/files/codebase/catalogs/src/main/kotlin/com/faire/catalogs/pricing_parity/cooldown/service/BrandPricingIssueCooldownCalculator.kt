package com.faire.catalogs.pricing_parity.cooldown.service

import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.CooldownType
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.pricing_parity.issue_cycle.service.isEnforcement
import org.joda.time.DateTime

private const val ENFORCEMENT_COOLDOWN_DAYS = 90
private const val REMEDIATION_COOLDOWN_DAYS = 30

internal enum class CooldownRestoreOutcome {
    ADDED,
    ALREADY_COVERED,
    EXPIRED,
    NO_COOLDOWN,
}

internal data class CooldownExpirationChange(
    val from: DateTime?,
    val to: DateTime,
    val type: CooldownType,
)

internal data class TypedCooldown(
    val expiresAt: DateTime,
    val type: CooldownType,
)

internal data class CooldownRestore(
    val outcome: CooldownRestoreOutcome,
    val changes: Map<PricingProgram, CooldownExpirationChange> = mapOf(),
)

internal object BrandPricingIssueCooldownCalculator {
    fun expirationsAfterClose(
        closingProgram: PricingProgram,
        startsAt: DateTime,
    ): Map<PricingProgram, DateTime> {
        return PricingProgram.entries.associateWith { targetProgram ->
            startsAt.plusDays(cooldownDays(closingProgram, targetProgram))
        }
    }

    fun expirationsForOpenCycle(blockExpiresAt: DateTime): Map<PricingProgram, DateTime> =
        PricingProgram.entries.associateWith { blockExpiresAt }

    fun exemptionFloor(
        expirations: Map<PricingProgram, DateTime>,
        now: DateTime,
    ): DateTime? = expirations.values.filter { now.isBefore(it) }.maxOrNull()

    fun earliestUnexpiredCooldownStart(now: DateTime): DateTime =
        now.minusDays(ENFORCEMENT_COOLDOWN_DAYS)

    fun typed(
        expirations: Map<PricingProgram, DateTime>,
        type: CooldownType,
    ): Map<PricingProgram, TypedCooldown> = expirations.mapValues { TypedCooldown(it.value, type) }

    fun merge(
        currentExpirations: Map<PricingProgram, DateTime>,
        currentTypes: Map<PricingProgram, CooldownType>,
        incoming: Map<PricingProgram, TypedCooldown>,
        now: DateTime,
    ): Map<PricingProgram, TypedCooldown> = incoming.mapValues { (program, cooldown) ->
        val current = currentExpirations[program]
        if (current == null || replaces(current, cooldown.expiresAt, now)) {
            cooldown
        } else {
            TypedCooldown(current, currentTypes[program] ?: CooldownType.OPEN_CYCLE)
        }
    }

    fun openCycleBlockPrograms(
        expirations: Map<PricingProgram, DateTime>,
        types: Map<PricingProgram, CooldownType>,
        blockExpiresAt: DateTime,
    ): Set<PricingProgram> = expirations
        .filter { (program, expiration) ->
            expiration.isEqual(blockExpiresAt) && types[program].let { it == null || it == CooldownType.OPEN_CYCLE }
        }
        .keys

    fun activeManualPrograms(
        expirations: Map<PricingProgram, DateTime>,
        types: Map<PricingProgram, CooldownType>,
        now: DateTime,
    ): Set<PricingProgram> = expirations
        .filter { (program, expiration) -> types[program] == CooldownType.MANUAL && now.isBefore(expiration) }
        .keys

    fun restore(
        incoming: Map<PricingProgram, DateTime>?,
        type: CooldownType,
        current: Map<PricingProgram, DateTime>,
        now: DateTime,
    ): CooldownRestore {
        if (incoming == null) return CooldownRestore(CooldownRestoreOutcome.NO_COOLDOWN)
        val unexpired = incoming.filterValues { now.isBefore(it) }
        if (unexpired.isEmpty()) return CooldownRestore(CooldownRestoreOutcome.EXPIRED)

        val changes = unexpired
            .filter { (program, expiration) ->
                val existing = current[program]
                existing == null || replaces(existing, expiration, now)
            }
            .mapValues { (program, expiration) ->
                CooldownExpirationChange(from = current[program], to = expiration, type = type)
            }
        if (changes.isEmpty()) return CooldownRestore(CooldownRestoreOutcome.ALREADY_COVERED)
        return CooldownRestore(CooldownRestoreOutcome.ADDED, changes)
    }

    private fun replaces(
        current: DateTime,
        incoming: DateTime,
        now: DateTime,
    ): Boolean = !now.isBefore(current) || current.isBefore(incoming)

    private fun cooldownDays(
        sourceProgram: PricingProgram,
        targetProgram: PricingProgram,
    ): Int {
        return if (sourceProgram.isEnforcement() && targetProgram.isEnforcement()) {
            ENFORCEMENT_COOLDOWN_DAYS
        } else {
            REMEDIATION_COOLDOWN_DAYS
        }
    }
}
