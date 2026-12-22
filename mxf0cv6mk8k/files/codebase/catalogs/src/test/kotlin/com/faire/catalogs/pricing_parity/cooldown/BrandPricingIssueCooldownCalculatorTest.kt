package com.faire.catalogs.pricing_parity.cooldown

import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.CooldownType.CLOSED_CYCLE
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.CooldownType.MANUAL
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.CooldownType.OPEN_CYCLE
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.UNDERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownCalculator
import com.faire.catalogs.pricing_parity.cooldown.service.CooldownExpirationChange
import com.faire.catalogs.pricing_parity.cooldown.service.CooldownRestore
import com.faire.catalogs.pricing_parity.cooldown.service.CooldownRestoreOutcome
import com.faire.catalogs.pricing_parity.cooldown.service.TypedCooldown
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val NOW = DateTime.parse("2026-11-24T12:00:00.000Z")

@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPricingIssueCooldownCalculatorTest {
    @Test
    fun `expirationsAfterClose of an enforcement cycle cools enforcement for 90 days and remediation for 30`() {
        val startsAt = NOW.minusDays(10)

        val expirations = BrandPricingIssueCooldownCalculator.expirationsAfterClose(WSP_ENFORCEMENT, startsAt)

        assertThat(expirations).isEqualTo(
            mapOf(
                WSP_ENFORCEMENT to startsAt.plusDays(90),
                MSRP_ENFORCEMENT to startsAt.plusDays(90),
                AMAZON_ENFORCEMENT to startsAt.plusDays(90),
                OVERPRICE_REMEDIATION to startsAt.plusDays(30),
                UNDERPRICE_REMEDIATION to startsAt.plusDays(30),
            ),
        )
    }

    @Test
    fun `expirationsAfterClose of a remediation cycle cools every program for 30 days`() {
        val startsAt = NOW.minusDays(10)

        val expirations = BrandPricingIssueCooldownCalculator.expirationsAfterClose(OVERPRICE_REMEDIATION, startsAt)

        assertThat(expirations).isEqualTo(PricingProgram.entries.associateWith { startsAt.plusDays(30) })
    }

    @Test
    fun `exemptionFloor is null without entries`() {
        assertThat(BrandPricingIssueCooldownCalculator.exemptionFloor(mapOf(), NOW)).isNull()
    }

    @Test
    fun `exemptionFloor ignores expired entries`() {
        val expirations = mapOf(WSP_ENFORCEMENT to NOW.minusDays(1), MSRP_ENFORCEMENT to NOW)

        assertThat(BrandPricingIssueCooldownCalculator.exemptionFloor(expirations, NOW)).isNull()
    }

    @Test
    fun `exemptionFloor is the latest unexpired expiration across programs`() {
        val expirations = mapOf(
            WSP_ENFORCEMENT to NOW.plusDays(10),
            MSRP_ENFORCEMENT to NOW.plusDays(90),
            OVERPRICE_REMEDIATION to NOW.minusDays(5),
        )

        assertThat(BrandPricingIssueCooldownCalculator.exemptionFloor(expirations, NOW)).isEqualTo(NOW.plusDays(90))
    }

    @Test
    fun `earliestUnexpiredCooldownStart is the longest cooldown before now`() {
        assertThat(BrandPricingIssueCooldownCalculator.earliestUnexpiredCooldownStart(NOW)).isEqualTo(NOW.minusDays(90))
    }

    @Test
    fun `restore without incoming expirations has no cooldown`() {
        val restore = BrandPricingIssueCooldownCalculator.restore(incoming = null, type = CLOSED_CYCLE, current = mapOf(), now = NOW)

        assertThat(restore).isEqualTo(CooldownRestore(CooldownRestoreOutcome.NO_COOLDOWN))
    }

    @Test
    fun `restore drops expirations that already ended`() {
        val incoming = mapOf(
            WSP_ENFORCEMENT to NOW.plusDays(20),
            OVERPRICE_REMEDIATION to NOW,
            UNDERPRICE_REMEDIATION to NOW.minusDays(40),
        )

        val restore = BrandPricingIssueCooldownCalculator.restore(incoming = incoming, type = CLOSED_CYCLE, current = mapOf(), now = NOW)

        assertThat(restore).isEqualTo(
            CooldownRestore(
                outcome = CooldownRestoreOutcome.ADDED,
                changes = mapOf(
                    WSP_ENFORCEMENT to CooldownExpirationChange(from = null, to = NOW.plusDays(20), type = CLOSED_CYCLE),
                ),
            ),
        )
    }

    @Test
    fun `restore is expired when every expiration already ended`() {
        val incoming = mapOf(WSP_ENFORCEMENT to NOW.minusDays(1), OVERPRICE_REMEDIATION to NOW)

        val restore = BrandPricingIssueCooldownCalculator.restore(incoming = incoming, type = CLOSED_CYCLE, current = mapOf(), now = NOW)

        assertThat(restore).isEqualTo(CooldownRestore(CooldownRestoreOutcome.EXPIRED))
    }

    @Test
    fun `restore only extends programs whose current expiration is earlier`() {
        val incoming = mapOf(
            WSP_ENFORCEMENT to NOW.plusDays(20),
            MSRP_ENFORCEMENT to NOW.plusDays(20),
            AMAZON_ENFORCEMENT to NOW.plusDays(20),
        )
        val current = mapOf(
            WSP_ENFORCEMENT to NOW.plusDays(5),
            MSRP_ENFORCEMENT to NOW.plusDays(20),
            AMAZON_ENFORCEMENT to NOW.plusDays(60),
        )

        val restore = BrandPricingIssueCooldownCalculator.restore(incoming = incoming, type = CLOSED_CYCLE, current = current, now = NOW)

        assertThat(restore).isEqualTo(
            CooldownRestore(
                outcome = CooldownRestoreOutcome.ADDED,
                changes = mapOf(
                    WSP_ENFORCEMENT to CooldownExpirationChange(
                        from = NOW.plusDays(5),
                        to = NOW.plusDays(20),
                        type = CLOSED_CYCLE,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `restore extends an expired current entry`() {
        val restore = BrandPricingIssueCooldownCalculator.restore(
            incoming = mapOf(WSP_ENFORCEMENT to NOW.plusDays(20)),
            type = CLOSED_CYCLE,
            current = mapOf(WSP_ENFORCEMENT to NOW.minusDays(3)),
            now = NOW,
        )

        assertThat(restore.changes).isEqualTo(
            mapOf(
                WSP_ENFORCEMENT to CooldownExpirationChange(
                    from = NOW.minusDays(3),
                    to = NOW.plusDays(20),
                    type = CLOSED_CYCLE,
                ),
            ),
        )
    }

    @Test
    fun `restore is already covered when no current expiration is earlier`() {
        val restore = BrandPricingIssueCooldownCalculator.restore(
            incoming = mapOf(WSP_ENFORCEMENT to NOW.plusDays(20), OVERPRICE_REMEDIATION to NOW.minusDays(1)),
            type = OPEN_CYCLE,
            current = mapOf(WSP_ENFORCEMENT to NOW.plusDays(20)),
            now = NOW,
        )

        assertThat(restore).isEqualTo(CooldownRestore(CooldownRestoreOutcome.ALREADY_COVERED))
    }

    @Test
    fun `merge takes the later incoming date with its type`() {
        val merged = BrandPricingIssueCooldownCalculator.merge(
            currentExpirations = mapOf(WSP_ENFORCEMENT to NOW.plusDays(14)),
            currentTypes = mapOf(WSP_ENFORCEMENT to OPEN_CYCLE),
            incoming = mapOf(WSP_ENFORCEMENT to TypedCooldown(NOW.plusDays(90), CLOSED_CYCLE)),
            now = NOW,
        )

        assertThat(merged).isEqualTo(mapOf(WSP_ENFORCEMENT to TypedCooldown(NOW.plusDays(90), CLOSED_CYCLE)))
    }

    @Test
    fun `merge keeps a later current entry and its type, per program`() {
        val merged = BrandPricingIssueCooldownCalculator.merge(
            currentExpirations = PricingProgram.entries.associateWith { NOW.plusDays(60) },
            currentTypes = PricingProgram.entries.associateWith { MANUAL },
            incoming = BrandPricingIssueCooldownCalculator.typed(
                expirations = BrandPricingIssueCooldownCalculator.expirationsAfterClose(WSP_ENFORCEMENT, NOW),
                type = CLOSED_CYCLE,
            ),
            now = NOW,
        )

        assertThat(merged).isEqualTo(
            mapOf(
                WSP_ENFORCEMENT to TypedCooldown(NOW.plusDays(90), CLOSED_CYCLE),
                MSRP_ENFORCEMENT to TypedCooldown(NOW.plusDays(90), CLOSED_CYCLE),
                AMAZON_ENFORCEMENT to TypedCooldown(NOW.plusDays(90), CLOSED_CYCLE),
                OVERPRICE_REMEDIATION to TypedCooldown(NOW.plusDays(60), MANUAL),
                UNDERPRICE_REMEDIATION to TypedCooldown(NOW.plusDays(60), MANUAL),
            ),
        )
    }

    @Test
    fun `merge keeps the current entry on a tie`() {
        val merged = BrandPricingIssueCooldownCalculator.merge(
            currentExpirations = mapOf(WSP_ENFORCEMENT to NOW.plusDays(14)),
            currentTypes = mapOf(WSP_ENFORCEMENT to MANUAL),
            incoming = mapOf(WSP_ENFORCEMENT to TypedCooldown(NOW.plusDays(14), OPEN_CYCLE)),
            now = NOW,
        )

        assertThat(merged).isEqualTo(mapOf(WSP_ENFORCEMENT to TypedCooldown(NOW.plusDays(14), MANUAL)))
    }

    @Test
    fun `merge treats an expired current entry as absent`() {
        val merged = BrandPricingIssueCooldownCalculator.merge(
            currentExpirations = mapOf(WSP_ENFORCEMENT to NOW.minusDays(1)),
            currentTypes = mapOf(WSP_ENFORCEMENT to MANUAL),
            incoming = mapOf(WSP_ENFORCEMENT to TypedCooldown(NOW.minusDays(2), CLOSED_CYCLE)),
            now = NOW,
        )

        assertThat(merged).isEqualTo(mapOf(WSP_ENFORCEMENT to TypedCooldown(NOW.minusDays(2), CLOSED_CYCLE)))
    }

    @Test
    fun `merge types a kept untyped entry as an open cycle`() {
        val merged = BrandPricingIssueCooldownCalculator.merge(
            currentExpirations = mapOf(WSP_ENFORCEMENT to NOW.plusDays(60)),
            currentTypes = mapOf(),
            incoming = mapOf(WSP_ENFORCEMENT to TypedCooldown(NOW.plusDays(14), OPEN_CYCLE)),
            now = NOW,
        )

        assertThat(merged).isEqualTo(mapOf(WSP_ENFORCEMENT to TypedCooldown(NOW.plusDays(60), OPEN_CYCLE)))
    }

    @Test
    fun `openCycleBlockPrograms matches open-cycle and untyped entries at the block date only`() {
        val blockExpiresAt = NOW.plusDays(14)
        val expirations = mapOf(
            WSP_ENFORCEMENT to blockExpiresAt,
            MSRP_ENFORCEMENT to blockExpiresAt,
            AMAZON_ENFORCEMENT to blockExpiresAt,
            OVERPRICE_REMEDIATION to blockExpiresAt,
            UNDERPRICE_REMEDIATION to NOW.plusDays(30),
        )
        val types = mapOf(
            WSP_ENFORCEMENT to OPEN_CYCLE,
            AMAZON_ENFORCEMENT to MANUAL,
            OVERPRICE_REMEDIATION to CLOSED_CYCLE,
            UNDERPRICE_REMEDIATION to OPEN_CYCLE,
        )

        assertThat(BrandPricingIssueCooldownCalculator.openCycleBlockPrograms(expirations, types, blockExpiresAt))
            .containsExactlyInAnyOrder(WSP_ENFORCEMENT, MSRP_ENFORCEMENT)
    }

    @Test
    fun `activeManualPrograms ignores expired and non-manual entries`() {
        val expirations = mapOf(
            WSP_ENFORCEMENT to NOW.plusDays(60),
            MSRP_ENFORCEMENT to NOW.minusDays(1),
            AMAZON_ENFORCEMENT to NOW.plusDays(60),
            OVERPRICE_REMEDIATION to NOW.plusDays(60),
        )
        val types = mapOf(
            WSP_ENFORCEMENT to MANUAL,
            MSRP_ENFORCEMENT to MANUAL,
            AMAZON_ENFORCEMENT to CLOSED_CYCLE,
        )

        assertThat(BrandPricingIssueCooldownCalculator.activeManualPrograms(expirations, types, NOW))
            .containsExactly(WSP_ENFORCEMENT)
    }

    @Test
    fun `restore tags each change with the replayed type`() {
        val restore = BrandPricingIssueCooldownCalculator.restore(
            incoming = mapOf(WSP_ENFORCEMENT to NOW.plusDays(14)),
            type = OPEN_CYCLE,
            current = mapOf(),
            now = NOW,
        )

        assertThat(restore.changes).isEqualTo(
            mapOf(WSP_ENFORCEMENT to CooldownExpirationChange(from = null, to = NOW.plusDays(14), type = OPEN_CYCLE)),
        )
    }
}
