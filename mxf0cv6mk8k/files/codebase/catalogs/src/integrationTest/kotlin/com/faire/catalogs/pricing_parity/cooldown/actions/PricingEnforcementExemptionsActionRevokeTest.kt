package com.faire.catalogs.pricing_parity.cooldown.actions

import com.faire.api.isForbidden
import com.faire.api.isNotFound
import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.BrandPricingIssueCycleTestHelper
import com.faire.catalogs.persistence.pricing_parity.cooldown.queries.BrandPricingIssueCooldownQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.pricing_parity.cooldown.endpoint.PricingEnforcementExemptionsAction
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.cooldown.service.toProto
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.misk.authentication.FaireAuthModule
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.PricingProgramCooldown
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.RevokePricingEnforcementExemptionRequest
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.RevokePricingEnforcementExemptionResponse
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.PricingProgramCooldown.CooldownType as ProtoCooldownType

private const val REASON = "Brand's MAP policy exception was withdrawn"
private const val GRANT_REASON = "Brand has an approved MAP policy exception"
private const val MISSING_CAPABILITY_MESSAGE = "Missing capabilities: [MANAGE_PRICING_PARITY_VIOLATIONS]"

private val NOW = DateTime.parse("2026-09-15T12:00:00.000Z")
private val EXEMPTION_EXPIRES_AT = DateTime.parse("2027-09-15T12:00:00.000Z")
private val CLOSED_CYCLE_COOLDOWN_EXPIRES_AT = DateTime.parse("2026-10-15T12:00:00.000Z")

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class PricingEnforcementExemptionsActionRevokeTest {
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
    private lateinit var cycleTestHelper: BrandPricingIssueCycleTestHelper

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
    fun `removes the exemption and deletes the emptied cooldown row`() {
        grantExemption()

        val response = admin.revokeExemption(brand.token, revokeRequest())

        assertThat(response.cooldowns).isEmpty()
        transactor.callPrimaryReadOnly { session ->
            assertThat(BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brand.token)).isNull()
        }
    }

    @Test
    fun `keeps the cooldowns left by a closed cycle`() {
        cycleTestHelper.createCycle(
            brandToken = brand.token,
            program = PricingProgram.OVERPRICE_REMEDIATION,
            windowStart = NOW.minusDays(30),
            windowEnd = NOW,
            cooldownStartsAt = NOW,
        )
        cooldownService.startCooldownsFor(
            brandToken = brand.token,
            closingProgram = PricingProgram.OVERPRICE_REMEDIATION,
        )
        grantExemption()

        val response = admin.revokeExemption(brand.token, revokeRequest())

        assertThat(response.cooldowns).containsExactlyElementsOf(
            PricingProgram.entries.map { program ->
                PricingProgramCooldown(
                    program = program.toProto(),
                    expiresAt = CLOSED_CYCLE_COOLDOWN_EXPIRES_AT.millis,
                    type = ProtoCooldownType.CLOSED_CYCLE,
                )
            },
        )
    }

    @Test
    fun `returns not found when there is nothing to revoke`() {
        assertThatThrownBy {
            admin.revokeExemption(brand.token, revokeRequest())
        }.isNotFound(
            "No active pricing exemption to revoke for " +
                "[WSP_ENFORCEMENT, MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT, OVERPRICE_REMEDIATION, UNDERPRICE_REMEDIATION]",
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `passes the request reason and the session user to the revoke log`() {
        grantExemption()

        admin.revokeExemption(brand.token, revokeRequest())

        val logEntry = TestInfoAppender.takeLastEntryContaining { it.message == "pricing_enforcement_exemption_revoked" }
        assertThat(logEntry?.metadata).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "reason" to REASON,
                "actorUserToken" to admin.userToken.id,
            ),
        )
    }

    @Test
    fun `is forbidden without the manage pricing parity violations capability`() {
        grantExemption()

        admin.withCapabilityRemoved(CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS) {
            assertThatThrownBy {
                admin.revokeExemption(brand.token, revokeRequest())
            }.isForbidden(MISSING_CAPABILITY_MESSAGE)
        }
    }

    @Test
    fun `is forbidden for a brand user session`() {
        grantExemption()
        admin.impersonate(brand)

        assertThatThrownBy {
            admin.revokeExemption(brand.token, revokeRequest())
        }.isForbidden(MISSING_CAPABILITY_MESSAGE)
    }

    private fun grantExemption() {
        cooldownService.setExemption(
            brandToken = brand.token,
            programs = PricingProgram.entries.toSet(),
            expiresAt = EXEMPTION_EXPIRES_AT,
            actorUserToken = admin.userToken,
            reason = GRANT_REASON,
        )
    }

    private fun revokeRequest(): RevokePricingEnforcementExemptionRequest =
        RevokePricingEnforcementExemptionRequest(reason = REASON)
}

private fun AdminUserTester.revokeExemption(
    brandToken: Token<BRAND>,
    request: RevokePricingEnforcementExemptionRequest,
): RevokePricingEnforcementExemptionResponse {
    return action<PricingEnforcementExemptionsAction>().revokePricingEnforcementExemption(brandToken, request)
}
