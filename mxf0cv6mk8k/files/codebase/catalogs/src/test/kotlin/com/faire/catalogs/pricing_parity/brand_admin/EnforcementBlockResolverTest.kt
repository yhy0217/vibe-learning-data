package com.faire.catalogs.pricing_parity.brand_admin

import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.CooldownType
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.pricing_parity.brand_admin.service.EnforcementBlockResolver
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldowns
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycle
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueHistory
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.pricing_parity.admin.EnforcementBlock
import com.faire.proto.pricing_parity.admin.PricingProgramEnum
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val ALL_PROGRAMS = listOf(
    PricingProgramEnum.PricingProgram.WSP_ENFORCEMENT,
    PricingProgramEnum.PricingProgram.MSRP_ENFORCEMENT,
    PricingProgramEnum.PricingProgram.AMAZON_ENFORCEMENT,
    PricingProgramEnum.PricingProgram.OVERPRICE_REMEDIATION,
    PricingProgramEnum.PricingProgram.UNDERPRICE_REMEDIATION,
)
private val ENFORCEMENT_PROGRAMS = ALL_PROGRAMS.take(3)
private val REMEDIATION_PROGRAMS = ALL_PROGRAMS.drop(3)

@TagProductArea(ProductArea.PRICING_PARITY)
internal class EnforcementBlockResolverTest {
    private val now = DateTime.parse("2026-06-15T12:00:00Z")
    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `nothing blocks a brand without cycles or exemptions`() {
        assertThat(resolve(cycles = listOf())).isEmpty()
    }

    @Test
    fun `an open cycle blocks every program until it closes`() {
        val openCycle = cycle(PricingProgram.MSRP_ENFORCEMENT, windowEnd = null)

        assertThat(resolve(cycles = listOf(openCycle))).containsExactly(
            EnforcementBlock(
                type = EnforcementBlock.Type.OPEN_CYCLE,
                programs = ALL_PROGRAMS,
                cycleToken = openCycle.token.id,
            ),
        )
    }

    @Test
    fun `a closed enforcement cycle cools enforcement programs for 90 days and remediation for 30`() {
        val cooldownStartsAt = now.minusDays(10)
        val closedCycle = cycle(PricingProgram.WSP_ENFORCEMENT, windowEnd = cooldownStartsAt)

        assertThat(resolve(cycles = listOf(closedCycle))).containsExactly(
            EnforcementBlock(
                type = EnforcementBlock.Type.CLOSED_CYCLE_COOLDOWN,
                programs = REMEDIATION_PROGRAMS,
                expiresAt = cooldownStartsAt.plusDays(30).millis,
                cycleToken = closedCycle.token.id,
            ),
            EnforcementBlock(
                type = EnforcementBlock.Type.CLOSED_CYCLE_COOLDOWN,
                programs = ENFORCEMENT_PROGRAMS,
                expiresAt = cooldownStartsAt.plusDays(90).millis,
                cycleToken = closedCycle.token.id,
            ),
        )
    }

    @Test
    fun `an exemption shows alongside the cooldown it covers, and only unexpired manual cooldowns are exemptions`() {
        val cooldownStartsAt = now.minusDays(80)
        val closedCycle = cycle(PricingProgram.MSRP_ENFORCEMENT, windowEnd = cooldownStartsAt)
        val exemptionExpiresAt = now.plusDays(30)
        val cooldowns = BrandPricingIssueCooldowns(
            cooldownExpirations = mapOf(
                PricingProgram.WSP_ENFORCEMENT to exemptionExpiresAt,
                PricingProgram.MSRP_ENFORCEMENT to exemptionExpiresAt,
                PricingProgram.AMAZON_ENFORCEMENT to now.minusDays(1),
                PricingProgram.OVERPRICE_REMEDIATION to now.plusDays(5),
            ),
            cooldownTypes = mapOf(
                PricingProgram.WSP_ENFORCEMENT to CooldownType.MANUAL,
                PricingProgram.MSRP_ENFORCEMENT to CooldownType.MANUAL,
                PricingProgram.AMAZON_ENFORCEMENT to CooldownType.MANUAL,
                PricingProgram.OVERPRICE_REMEDIATION to CooldownType.CLOSED_CYCLE,
            ),
        )

        assertThat(resolve(cycles = listOf(closedCycle), cooldowns = cooldowns)).containsExactly(
            EnforcementBlock(
                type = EnforcementBlock.Type.ADMIN_EXEMPTION,
                programs = listOf(
                    PricingProgramEnum.PricingProgram.WSP_ENFORCEMENT,
                    PricingProgramEnum.PricingProgram.MSRP_ENFORCEMENT,
                ),
                expiresAt = exemptionExpiresAt.millis,
            ),
            EnforcementBlock(
                type = EnforcementBlock.Type.CLOSED_CYCLE_COOLDOWN,
                programs = listOf(PricingProgramEnum.PricingProgram.OVERPRICE_REMEDIATION),
                expiresAt = now.plusDays(5).millis,
            ),
            EnforcementBlock(
                type = EnforcementBlock.Type.CLOSED_CYCLE_COOLDOWN,
                programs = ENFORCEMENT_PROGRAMS,
                expiresAt = cooldownStartsAt.plusDays(90).millis,
                cycleToken = closedCycle.token.id,
            ),
        )
    }

    @Test
    fun `a stored cooldown that outlasts the latest closed cycle's names the cycle that started it`() {
        val enforcementClosedAt = now.minusDays(75)
        val enforcementCycle = cycle(PricingProgram.MSRP_ENFORCEMENT, windowEnd = enforcementClosedAt)
        val remediationCycle = cycle(PricingProgram.OVERPRICE_REMEDIATION, windowEnd = enforcementClosedAt.plusDays(40))
        val cooldowns = BrandPricingIssueCooldowns(
            cooldownExpirations = listOf(
                PricingProgram.WSP_ENFORCEMENT,
                PricingProgram.MSRP_ENFORCEMENT,
                PricingProgram.AMAZON_ENFORCEMENT,
            ).associateWith { enforcementClosedAt.plusDays(90) },
            cooldownTypes = PricingProgram.entries.associateWith { CooldownType.CLOSED_CYCLE },
        )

        assertThat(resolve(cycles = listOf(enforcementCycle, remediationCycle), cooldowns = cooldowns)).containsExactly(
            EnforcementBlock(
                type = EnforcementBlock.Type.CLOSED_CYCLE_COOLDOWN,
                programs = ENFORCEMENT_PROGRAMS,
                expiresAt = enforcementClosedAt.plusDays(90).millis,
                cycleToken = enforcementCycle.token.id,
            ),
        )
    }

    @Test
    fun `an open cycle hides cooldowns but not exemptions`() {
        val openCycle = cycle(PricingProgram.WSP_ENFORCEMENT, windowEnd = null)
        val exemptionExpiresAt = now.plusDays(10)
        val cooldowns = BrandPricingIssueCooldowns(
            cooldownExpirations = mapOf(
                PricingProgram.WSP_ENFORCEMENT to exemptionExpiresAt,
                PricingProgram.MSRP_ENFORCEMENT to now.plusDays(20),
            ),
            cooldownTypes = mapOf(
                PricingProgram.WSP_ENFORCEMENT to CooldownType.MANUAL,
                PricingProgram.MSRP_ENFORCEMENT to CooldownType.OPEN_CYCLE,
            ),
        )

        assertThat(resolve(cycles = listOf(openCycle), cooldowns = cooldowns)).containsExactly(
            EnforcementBlock(
                type = EnforcementBlock.Type.OPEN_CYCLE,
                programs = ALL_PROGRAMS,
                cycleToken = openCycle.token.id,
            ),
            EnforcementBlock(
                type = EnforcementBlock.Type.ADMIN_EXEMPTION,
                programs = listOf(PricingProgramEnum.PricingProgram.WSP_ENFORCEMENT),
                expiresAt = exemptionExpiresAt.millis,
            ),
        )
    }

    private fun resolve(
        cycles: List<BrandPricingIssueCycle>,
        cooldowns: BrandPricingIssueCooldowns = BrandPricingIssueCooldowns(),
    ): List<EnforcementBlock> = EnforcementBlockResolver.resolve(BrandPricingIssueHistory.from(cycles), cooldowns, now)

    private fun cycle(program: PricingProgram, windowEnd: DateTime?): BrandPricingIssueCycle = BrandPricingIssueCycle(
        token = Token.generate<BRAND_PRICING_ISSUE_CYCLE>(),
        brandToken = brandToken,
        program = program,
        windowStart = (windowEnd ?: now).minusDays(14),
        windowEnd = windowEnd,
        closeReason = null,
        cooldownStartsAt = windowEnd,
        actionDeadlineAt = null,
        countAsViolation = false,
    )
}
