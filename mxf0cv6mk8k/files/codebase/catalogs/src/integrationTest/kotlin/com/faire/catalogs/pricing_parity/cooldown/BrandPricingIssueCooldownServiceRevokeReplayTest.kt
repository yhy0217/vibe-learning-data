package com.faire.catalogs.pricing_parity.cooldown

import com.faire.brand.createBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.BrandPricingIssueCycleTestHelper
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.CooldownType
import com.faire.catalogs.persistence.pricing_parity.cooldown.queries.BrandPricingIssueCooldownQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val GRANT_REASON = "Brand has an approved MAP policy exception"
private const val REVOKE_REASON = "Brand's MAP policy exception was withdrawn"

private val NOW = DateTime.parse("2026-09-15T12:00:00.000Z")
private val EXEMPTION_EXPIRES_AT = DateTime.parse("2027-09-15T12:00:00.000Z")
private val OPEN_CYCLE_BLOCK_EXPIRES_AT = NOW.plusDays(14)
private val ACTOR_USER_TOKEN = Token.generate<USER>()
private val ENFORCEMENT_PROGRAMS = setOf(WSP_ENFORCEMENT, MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT)

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPricingIssueCooldownServiceRevokeReplayTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var service: BrandPricingIssueCooldownService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var cycleTestHelper: BrandPricingIssueCycleTestHelper

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        clock.setNow(NOW)
        brandToken = serviceEventFixture.createBrand().token
    }

    @Test
    fun `revokeExemption during an open cycle restores the open-cycle block`() {
        cycleTestHelper.createCycle(
            brandToken = brandToken,
            program = MSRP_ENFORCEMENT,
            windowStart = NOW.minusDays(1),
            cooldownBlockExpiresAt = OPEN_CYCLE_BLOCK_EXPIRES_AT,
        )
        transactor.callPrimary { session ->
            service.blockForOpenCycle(session, brandToken, OPEN_CYCLE_BLOCK_EXPIRES_AT)
        }
        grantAndRevokeEveryProgram()

        assertCooldownRow(
            expirations = PricingProgram.entries.associateWith { OPEN_CYCLE_BLOCK_EXPIRES_AT },
            types = PricingProgram.entries.associateWith { CooldownType.OPEN_CYCLE },
        )
        assertThat(service.getCooldowns(brandToken).cooldownExpirations)
            .isEqualTo(PricingProgram.entries.associateWith { OPEN_CYCLE_BLOCK_EXPIRES_AT })
    }

    @Test
    fun `revokeExemption after a closed cycle restores its cooldowns`() {
        val cooldownStartsAt = NOW.minusDays(10)
        cycleTestHelper.createCycle(
            brandToken = brandToken,
            program = WSP_ENFORCEMENT,
            windowStart = cooldownStartsAt.minusDays(30),
            windowEnd = cooldownStartsAt,
            cooldownStartsAt = cooldownStartsAt,
        )
        grantAndRevokeEveryProgram()

        assertCooldownRow(
            expirations = PricingProgram.entries.associateWith { cooldownStartsAt.plusDays(30) } +
                ENFORCEMENT_PROGRAMS.associateWith { cooldownStartsAt.plusDays(90) },
            types = PricingProgram.entries.associateWith { CooldownType.CLOSED_CYCLE },
        )
    }

    private fun grantAndRevokeEveryProgram() {
        val programs = PricingProgram.entries.toSet()
        service.setExemption(brandToken, programs, EXEMPTION_EXPIRES_AT, ACTOR_USER_TOKEN, GRANT_REASON)
        service.revokeExemption(brandToken, programs, ACTOR_USER_TOKEN, REVOKE_REASON)
    }

    private fun assertCooldownRow(
        expirations: Map<PricingProgram, DateTime>,
        types: Map<PricingProgram, CooldownType>,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbCooldown = BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)
            assertThat(dbCooldown).isNotNull()
            with(dbCooldown!!) {
                assertThat(cooldownPrograms).containsExactlyInAnyOrderElementsOf(expirations.keys)
                assertThat(cooldownExpirations).isEqualTo(expirations)
                assertThat(cooldownTypes).isEqualTo(types)
                assertThat(nextExpirationAt).isEqualTo(expirations.values.min())
            }
        }
    }
}
