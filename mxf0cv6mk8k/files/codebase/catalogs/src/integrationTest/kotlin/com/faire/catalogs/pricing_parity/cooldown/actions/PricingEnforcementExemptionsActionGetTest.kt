package com.faire.catalogs.pricing_parity.cooldown.actions

import com.faire.api.isForbidden
import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.CooldownType
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.DbBrandPricingIssueCooldown
import com.faire.catalogs.persistence.pricing_parity.cooldown.queries.BrandPricingIssueCooldownQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.pricing_parity.cooldown.endpoint.PricingEnforcementExemptionsAction
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.misk.authentication.FaireAuthModule
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.GetPricingEnforcementCooldownStateResponse
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.PricingProgramCooldown
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.PricingProgramCooldown.CooldownType as ProtoCooldownType
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.PricingProgramCooldown.PricingProgram as ProtoPricingProgram

private const val MISSING_CAPABILITY_MESSAGE = "Missing capabilities: [MANAGE_PRICING_PARITY_VIOLATIONS]"

private val NOW = DateTime.parse("2026-09-15T12:00:00.000Z")
private val CYCLE_CLOSED_AT = DateTime.parse("2026-08-01T12:00:00.000Z")
private val ENFORCEMENT_COOLDOWN_EXPIRES_AT = DateTime.parse("2026-10-30T12:00:00.000Z")
private val OPEN_CYCLE_BLOCK_EXPIRES_AT = DateTime.parse("2026-09-29T12:00:00.000Z")

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class PricingEnforcementExemptionsActionGetTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestCatalogsAppModule)
            install(FaireAuthModule())
        }
    }

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var cooldownService: BrandPricingIssueCooldownService

    @Inject
    private lateinit var cooldownFactory: DbBrandPricingIssueCooldown.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brand: BrandEvent
    private lateinit var admin: AdminUserTester

    @BeforeEach
    fun setUp() {
        clock.setNow(NOW)
        brand = serviceEventFixture.createBrand()
        admin = adminUserTesterFactory.create(capabilities = setOf(CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS))
    }

    @Test
    fun `returns the unexpired cooldowns left by a closed cycle`() {
        clock.setNow(CYCLE_CLOSED_AT)
        cooldownService.startCooldownsFor(brandToken = brand.token, closingProgram = PricingProgram.MSRP_ENFORCEMENT)
        clock.setNow(NOW)

        val response = admin.getCooldownState(brand.token)

        assertThat(response.cooldowns).containsExactly(
            PricingProgramCooldown(
                program = ProtoPricingProgram.WSP_ENFORCEMENT,
                expiresAt = ENFORCEMENT_COOLDOWN_EXPIRES_AT.millis,
                type = ProtoCooldownType.CLOSED_CYCLE,
            ),
            PricingProgramCooldown(
                program = ProtoPricingProgram.MSRP_ENFORCEMENT,
                expiresAt = ENFORCEMENT_COOLDOWN_EXPIRES_AT.millis,
                type = ProtoCooldownType.CLOSED_CYCLE,
            ),
            PricingProgramCooldown(
                program = ProtoPricingProgram.AMAZON_ENFORCEMENT,
                expiresAt = ENFORCEMENT_COOLDOWN_EXPIRES_AT.millis,
                type = ProtoCooldownType.CLOSED_CYCLE,
            ),
        )
    }

    @Test
    fun `returns an open cycle block as an open cycle`() {
        transactor.callPrimary { session ->
            cooldownService.blockForOpenCycle(session, brand.token, OPEN_CYCLE_BLOCK_EXPIRES_AT)
        }

        val response = admin.getCooldownState(brand.token)

        assertThat(response.cooldowns.map { it.type }).containsOnly(ProtoCooldownType.OPEN_CYCLE)
    }

    @Test
    fun `returns an untyped entry as unknown`() {
        transactor.callPrimary { session ->
            cooldownFactory.create(
                session = session,
                brandToken = brand.token,
                cooldownPrograms = setOf(PricingProgram.WSP_ENFORCEMENT),
                cooldownExpirations = mapOf(PricingProgram.WSP_ENFORCEMENT to OPEN_CYCLE_BLOCK_EXPIRES_AT),
            )
        }

        val response = admin.getCooldownState(brand.token)

        assertThat(response.cooldowns).containsExactly(
            PricingProgramCooldown(
                program = ProtoPricingProgram.WSP_ENFORCEMENT,
                expiresAt = OPEN_CYCLE_BLOCK_EXPIRES_AT.millis,
                type = ProtoCooldownType.COOLDOWN_TYPE_UNKNOWN,
            ),
        )
    }

    @Test
    fun `returns no cooldowns for an unknown brand`() {
        val response = admin.getCooldownState(Token.generate())

        assertThat(response.cooldowns).isEmpty()
    }

    @Test
    fun `bypasses a stale in-memory cache after a grant on another pod without changing cached reads`() {
        assertThat(cooldownService.getCooldowns(brand.token).cooldownExpirations).isEmpty()
        transactor.callPrimary { session ->
            cooldownFactory.create(
                session = session,
                brandToken = brand.token,
                cooldownPrograms = setOf(PricingProgram.MSRP_ENFORCEMENT),
                cooldownExpirations = mapOf(PricingProgram.MSRP_ENFORCEMENT to ENFORCEMENT_COOLDOWN_EXPIRES_AT),
                cooldownTypes = mapOf(PricingProgram.MSRP_ENFORCEMENT to CooldownType.MANUAL),
            )
        }

        assertThat(cooldownService.getCooldowns(brand.token).cooldownExpirations).isEmpty()
        val response = admin.getCooldownState(brand.token)
        assertThat(response.cooldowns).containsExactly(
            PricingProgramCooldown(
                program = ProtoPricingProgram.MSRP_ENFORCEMENT,
                expiresAt = ENFORCEMENT_COOLDOWN_EXPIRES_AT.millis,
                type = ProtoCooldownType.MANUAL,
            ),
        )
    }

    @Test
    fun `bypasses a stale in-memory cache after a revoke on another pod without changing cached reads`() {
        transactor.callPrimary { session ->
            cooldownFactory.create(
                session = session,
                brandToken = brand.token,
                cooldownPrograms = setOf(PricingProgram.MSRP_ENFORCEMENT),
                cooldownExpirations = mapOf(PricingProgram.MSRP_ENFORCEMENT to ENFORCEMENT_COOLDOWN_EXPIRES_AT),
                cooldownTypes = mapOf(PricingProgram.MSRP_ENFORCEMENT to CooldownType.MANUAL),
            )
        }
        assertThat(cooldownService.getCooldowns(brand.token).blockedPrograms)
            .containsExactly(PricingProgram.MSRP_ENFORCEMENT)
        transactor.callPrimary { session ->
            val dbCooldown = BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brand.token)!!
            session.delete(dbCooldown)
        }

        assertThat(cooldownService.getCooldowns(brand.token).blockedPrograms)
            .containsExactly(PricingProgram.MSRP_ENFORCEMENT)
        assertThat(admin.getCooldownState(brand.token).cooldowns).isEmpty()
    }

    @Test
    fun `is forbidden without the manage pricing parity violations capability`() {
        admin.withCapabilityRemoved(CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS) {
            assertThatThrownBy {
                admin.getCooldownState(brand.token)
            }.isForbidden(MISSING_CAPABILITY_MESSAGE)
        }
    }

    @Test
    fun `is forbidden for a brand user session`() {
        admin.impersonate(brand)

        assertThatThrownBy {
            admin.getCooldownState(brand.token)
        }.isForbidden(MISSING_CAPABILITY_MESSAGE)
    }
}

private fun AdminUserTester.getCooldownState(brandToken: Token<BRAND>): GetPricingEnforcementCooldownStateResponse {
    return action<PricingEnforcementExemptionsAction>().getPricingEnforcementCooldownState(brandToken)
}
