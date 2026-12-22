package com.faire.catalogs.pricing_parity.brand_admin.service

import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.CooldownType
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldowns
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueHistory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.pricing_parity.admin.EnforcementBlock
import org.joda.time.DateTime

/**
 * What currently stops a new pricing issue cycle from opening for a brand, for the admin tab:
 * - OPEN_CYCLE: the brand's open cycle, which blocks every program until it closes;
 * - ADMIN_EXEMPTION: the brand's unexpired MANUAL cooldowns;
 * - CLOSED_CYCLE_COOLDOWN: per program, the later of [BrandPricingIssueHistory.cooldownExpirations] and the brand's
 *   other unexpired stored cooldowns, which enforcement also blocks on. The block names the closed cycle whose
 *   cooldown ends then, when one does.
 *
 * Exemption and cooldown come from different sources, so an exemption granted over a cooldown shows both. Programs
 * that share a type, an expiry and a cycle are one block.
 */
@TagProductArea(ProductArea.PRICING_PARITY)
internal object EnforcementBlockResolver {
    fun resolve(
        history: BrandPricingIssueHistory,
        cooldowns: BrandPricingIssueCooldowns,
        now: DateTime,
    ): List<EnforcementBlock> {
        val openCycle = history.current
        val (exemptions, storedCooldowns) = cooldowns.cooldownExpirations
            .filterValues { now.isBefore(it) }
            .entries
            .partition { (program, _) -> cooldowns.cooldownTypes[program] == CooldownType.MANUAL }
        val exemptionBlocks = exemptions.toBlocks(EnforcementBlock.Type.ADMIN_EXEMPTION) { _, _ -> null }
        if (openCycle != null) {
            val openCycleBlock = EnforcementBlock(
                type = EnforcementBlock.Type.OPEN_CYCLE,
                programs = PricingProgram.entries.map { it.toAdminProto() },
                cycleToken = openCycle.token.id,
            )
            return listOf(openCycleBlock) + exemptionBlocks
        }

        val historyCooldowns = history.cooldownExpirations(now)
        val storedByProgram = storedCooldowns.associate { it.key to it.value }
        val cooldownBlocks = (historyCooldowns.keys + storedByProgram.keys)
            .associateWith { program -> listOfNotNull(historyCooldowns[program], storedByProgram[program]).max() }
            .entries
            .toBlocks(EnforcementBlock.Type.CLOSED_CYCLE_COOLDOWN) { program, expiresAt ->
                history.cooldownOriginFor(program, expiresAt)?.token?.id
            }
        return exemptionBlocks + cooldownBlocks
    }

    private fun Collection<Map.Entry<PricingProgram, DateTime>>.toBlocks(
        type: EnforcementBlock.Type,
        cycleTokenFor: (PricingProgram, DateTime) -> String?,
    ): List<EnforcementBlock> = groupBy({ (program, expiresAt) -> expiresAt to cycleTokenFor(program, expiresAt) }, { it.key })
        .entries
        .sortedWith(compareBy({ it.key.first }, { it.key.second }))
        .map { (key, programs) ->
            val (expiresAt, cycleToken) = key
            EnforcementBlock(
                type = type,
                programs = programs.sorted().map { it.toAdminProto() },
                expiresAt = expiresAt.millis,
                cycleToken = cycleToken,
            )
        }
}
