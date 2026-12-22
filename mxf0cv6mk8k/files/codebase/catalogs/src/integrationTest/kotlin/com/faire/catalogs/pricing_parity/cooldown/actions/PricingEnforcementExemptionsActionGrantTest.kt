package com.faire.catalogs.pricing_parity.cooldown.actions

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.api.isNotFound
import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.cooldown.endpoint.PricingEnforcementExemptionsAction
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.misk.authentication.FaireAuthModule
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.GetPricingEnforcementCooldownStateResponse
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.GrantPricingEnforcementExemptionRequest
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.GrantPricingEnforcementExemptionResponse
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.PricingProgramCooldown
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.PricingProgramCooldown.CooldownType
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.PricingProgramCooldown.PricingProgram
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

private const val REASON = "Brand has an approved MAP policy exception"
private const val MAX_REASON_LENGTH = 1000
private const val REASON_TOO_LONG_MESSAGE = "reason must be at most 1000 characters"
private const val MISSING_CAPABILITY_MESSAGE = "Missing capabilities: [MANAGE_PRICING_PARITY_VIOLATIONS]"

private val NOW = DateTime.parse("2026-09-15T12:00:00.000Z")
private val PAST = DateTime.parse("2026-09-14T12:00:00.000Z")
private val EXPIRES_AT = DateTime.parse("2027-09-15T12:00:00.000Z")

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class PricingEnforcementExemptionsActionGrantTest {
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
    private lateinit var pricingIssueTestHelper: ProductUniverseProductOptionPriceTestHelper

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
    fun `exempts every program until the expiry`() {
        val response = admin.grantExemption(brand.token, grantRequest())

        assertThat(response.cooldowns).containsExactly(
            manualCooldown(PricingProgram.WSP_ENFORCEMENT),
            manualCooldown(PricingProgram.MSRP_ENFORCEMENT),
            manualCooldown(PricingProgram.AMAZON_ENFORCEMENT),
            manualCooldown(PricingProgram.OVERPRICE_REMEDIATION),
            manualCooldown(PricingProgram.UNDERPRICE_REMEDIATION),
        )
        assertThat(admin.getCooldownState(brand.token).cooldowns).isEqualTo(response.cooldowns)
    }

    @Test
    fun `rejects a reason longer than the maximum length`() {
        assertThatThrownBy {
            admin.grantExemption(brand.token, grantRequest(reason = "a".repeat(MAX_REASON_LENGTH + 1)))
        }.isBadRequest(REASON_TOO_LONG_MESSAGE)
    }

    @Test
    fun `rejects an expiry in the past`() {
        assertThatThrownBy {
            admin.grantExemption(brand.token, grantRequest(expiresAt = PAST))
        }.isBadRequest("expiresAt must be in the future")
    }

    @Test
    fun `rejects an expiry that is not after the latest cooldown and names the date`() {
        admin.grantExemption(brand.token, grantRequest())

        assertThatThrownBy {
            admin.grantExemption(brand.token, grantRequest(expiresAt = EXPIRES_AT))
        }.isBadRequest("Exemption expiry must be after $EXPIRES_AT, the latest current cooldown expiry")
        admin.grantExemption(brand.token, grantRequest(expiresAt = EXPIRES_AT.plusDays(1)))
    }

    @Test
    fun `returns not found for an unknown brand`() {
        val brandToken = Token.generate<BRAND>()

        assertThatThrownBy {
            admin.grantExemption(brandToken, grantRequest())
        }.isNotFound("No CatalogBrand found with token of $brandToken")
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `passes the request reason and the session user to the grant log`() {
        admin.grantExemption(brand.token, grantRequest())

        val logEntry = TestInfoAppender.takeLastEntryContaining { it.message == "pricing_enforcement_exemption_granted" }
        assertThat(logEntry?.metadata).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "reason" to REASON,
                "actorUserToken" to admin.userToken.id,
            ),
        )
    }

    @Test
    fun `leaves pending pricing issues pending`() {
        val pricingIssueToken = pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
        ).single()

        admin.grantExemption(brand.token, grantRequest())

        assertThat(statusOf(pricingIssueToken)).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
    }

    @Test
    fun `is forbidden without the manage pricing parity violations capability`() {
        admin.withCapabilityRemoved(CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS) {
            assertThatThrownBy {
                admin.grantExemption(brand.token, grantRequest())
            }.isForbidden(MISSING_CAPABILITY_MESSAGE)
        }
    }

    @Test
    fun `is forbidden for a brand user session`() {
        admin.impersonate(brand)

        assertThatThrownBy {
            admin.grantExemption(brand.token, grantRequest())
        }.isForbidden(MISSING_CAPABILITY_MESSAGE)
    }

    private fun statusOf(
        token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    ): ProductUniverseProductOptionPriceStatus {
        return transactor.callPrimaryReadOnly { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, token).status
        }
    }

    private fun grantRequest(
        reason: String = REASON,
        expiresAt: DateTime = EXPIRES_AT,
    ): GrantPricingEnforcementExemptionRequest = GrantPricingEnforcementExemptionRequest(
        reason = reason,
        expiresAt = expiresAt.millis,
    )
}

private fun AdminUserTester.grantExemption(
    brandToken: Token<BRAND>,
    request: GrantPricingEnforcementExemptionRequest,
): GrantPricingEnforcementExemptionResponse {
    return action<PricingEnforcementExemptionsAction>().grantPricingEnforcementExemption(brandToken, request)
}

private fun AdminUserTester.getCooldownState(brandToken: Token<BRAND>): GetPricingEnforcementCooldownStateResponse {
    return action<PricingEnforcementExemptionsAction>().getPricingEnforcementCooldownState(brandToken)
}

private fun manualCooldown(program: PricingProgram): PricingProgramCooldown =
    PricingProgramCooldown(program = program, expiresAt = EXPIRES_AT.millis, type = CooldownType.MANUAL)
