package com.faire.catalogs.pricing_parity.issue_cycle.actions

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.api.isNotFound
import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.BrandPricingIssueCycleTestHelper
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.pricing_parity.issue_cycle.endpoint.PricingEnforcementDeadlinesAction
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.misk.authentication.FaireAuthModule
import com.faire.proto.pricing_parity.pricing_enforcement_deadlines.ExtendPricingEnforcementDeadlineRequest
import com.faire.proto.pricing_parity.pricing_enforcement_deadlines.ExtendPricingEnforcementDeadlineResponse
import com.faire.proto.pricing_parity.pricing_enforcement_deadlines.PricingEnforcementDeadline.PricingProgram.MSRP_ENFORCEMENT
import com.faire.proto.pricing_parity.pricing_enforcement_deadlines.PricingEnforcementDeadline.Source.STORED
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val REASON = "Brand is waiting on a supplier price list"
private const val RESOLUTION_DEADLINE_DAYS = 8
private const val MISSING_CAPABILITY_MESSAGE = "Missing capabilities: [MANAGE_PRICING_PARITY_VIOLATIONS]"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class PricingEnforcementDeadlinesActionExtendTest {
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
    private lateinit var clock: TestClock

    @Inject
    private lateinit var cycleTestHelper: BrandPricingIssueCycleTestHelper

    @Inject
    private lateinit var priceTestHelper: ProductUniverseProductOptionPriceTestHelper

    private lateinit var brand: BrandEvent
    private lateinit var admin: AdminUserTester
    private lateinit var now: DateTime
    private lateinit var readyForActionsAt: DateTime
    private lateinit var originalDeadlineAt: DateTime

    @BeforeEach
    fun setUp() {
        brand = serviceEventFixture.createBrand()
        admin = adminUserTesterFactory.create(capabilities = setOf(CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS))
        now = clock.currentDateTime().withMillisOfSecond(0)
        readyForActionsAt = now.minusDays(1)
        originalDeadlineAt = readyForActionsAt.plusDays(RESOLUTION_DEADLINE_DAYS)
    }

    @Test
    fun `extends the deadline and returns the updated deadline`() {
        createOpenMsrpCycleWithStampedIssue()
        val requestedDeadlineAt = now.plusDays(14)

        val deadline = admin.extendDeadline(brand.token, extendRequest(requestedDeadlineAt)).deadline!!

        with(deadline) {
            assertThat(program).isEqualTo(MSRP_ENFORCEMENT)
            assertThat(deadlineAt).isEqualTo(requestedDeadlineAt.millis)
            assertThat(source).isEqualTo(STORED)
        }
        with(deadline.extensions.single()) {
            assertThat(previousDeadlineAt).isEqualTo(originalDeadlineAt.millis)
            assertThat(newDeadlineAt).isEqualTo(requestedDeadlineAt.millis)
            assertThat(reason).isEqualTo(REASON)
            assertThat(grantedByUserToken).isEqualTo(admin.basicUser.token)
        }
    }

    @Test
    fun `rejects a blank reason`() {
        createOpenMsrpCycleWithStampedIssue()

        assertThatThrownBy {
            admin.extendDeadline(brand.token, extendRequest(now.plusDays(14), reason = "   "))
        }.isBadRequest("reason must not be blank")
    }

    @Test
    fun `rejects a missing new deadline`() {
        createOpenMsrpCycleWithStampedIssue()

        assertThatThrownBy {
            admin.extendDeadline(brand.token, ExtendPricingEnforcementDeadlineRequest(reason = REASON))
        }.isBadRequest("Validation failed: ExtendPricingEnforcementDeadlineRequest - newDeadlineAt: Field is required")
    }

    @Test
    fun `rejects a brand without an open enforcement cycle`() {
        assertThatThrownBy {
            admin.extendDeadline(brand.token, extendRequest(now.plusDays(14)))
        }.isNotFound("The brand has no open MSRP or Amazon enforcement cycle")
    }

    @Test
    fun `is forbidden without the manage pricing parity violations capability`() {
        admin.withCapabilityRemoved(CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS) {
            assertThatThrownBy {
                admin.extendDeadline(brand.token, extendRequest(now.plusDays(14)))
            }.isForbidden(MISSING_CAPABILITY_MESSAGE)
        }
    }

    @Test
    fun `is forbidden for a brand user session`() {
        admin.impersonate(brand)

        assertThatThrownBy {
            admin.extendDeadline(brand.token, extendRequest(now.plusDays(14)))
        }.isForbidden(MISSING_CAPABILITY_MESSAGE)
    }

    private fun createOpenMsrpCycleWithStampedIssue() {
        priceTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            capturedAt = now,
            status = PENDING,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
        )
        cycleTestHelper.createCycle(
            brandToken = brand.token,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = readyForActionsAt,
            actionDeadlineAt = originalDeadlineAt,
        )
    }

    private fun extendRequest(
        newDeadlineAt: DateTime,
        reason: String = REASON,
    ): ExtendPricingEnforcementDeadlineRequest = ExtendPricingEnforcementDeadlineRequest(
        newDeadlineAt = newDeadlineAt.millis,
        reason = reason,
    )
}

private fun AdminUserTester.extendDeadline(
    brandToken: Token<BRAND>,
    request: ExtendPricingEnforcementDeadlineRequest,
): ExtendPricingEnforcementDeadlineResponse {
    return action<PricingEnforcementDeadlinesAction>().extendPricingEnforcementDeadline(brandToken, request)
}
