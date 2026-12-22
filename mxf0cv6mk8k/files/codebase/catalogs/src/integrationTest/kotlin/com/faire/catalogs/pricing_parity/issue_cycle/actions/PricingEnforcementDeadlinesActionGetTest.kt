package com.faire.catalogs.pricing_parity.issue_cycle.actions

import com.faire.api.isForbidden
import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.BrandPricingIssueCycleTestHelper
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.deadline_extension.entities.DbBrandPricingIssueDeadlineExtension
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.pricing_parity.issue_cycle.endpoint.PricingEnforcementDeadlinesAction
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.misk.authentication.FaireAuthModule
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.pricing_enforcement_deadlines.ExtendPricingEnforcementDeadlineRequest
import com.faire.proto.pricing_parity.pricing_enforcement_deadlines.GetPricingEnforcementDeadlineResponse
import com.faire.proto.pricing_parity.pricing_enforcement_deadlines.PricingEnforcementDeadline.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.proto.pricing_parity.pricing_enforcement_deadlines.PricingEnforcementDeadline.PricingProgram.MSRP_ENFORCEMENT
import com.faire.proto.pricing_parity.pricing_enforcement_deadlines.PricingEnforcementDeadline.Source.DERIVED
import com.faire.proto.pricing_parity.pricing_enforcement_deadlines.PricingEnforcementDeadline.Source.STORED
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val REASON = "Brand is waiting on a supplier price list"
private const val RESOLUTION_DEADLINE_DAYS = 8
private const val MISSING_CAPABILITY_MESSAGE = "Missing capabilities: [MANAGE_PRICING_PARITY_VIOLATIONS]"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class PricingEnforcementDeadlinesActionGetTest {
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
    private lateinit var transactor: Transactor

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
    fun `returns no deadline without an open cycle`() {
        val response = admin.getDeadline(brand.token)

        assertThat(response.deadline).isNull()
    }

    @Test
    fun `returns no deadline for an unknown brand`() {
        val response = admin.getDeadline(Token.generate())

        assertThat(response.deadline).isNull()
    }

    @Test
    fun `returns no deadline for an open WSP cycle`() {
        createOpenCycleWithStampedIssue(PricingProgram.WSP_ENFORCEMENT, actionDeadlineAt = null)

        val response = admin.getDeadline(brand.token)

        assertThat(response.deadline).isNull()
    }

    @Test
    fun `returns the open cycle's stored deadline with its extensions newest first`() {
        createOpenCycleWithStampedIssue(PricingProgram.MSRP_ENFORCEMENT, actionDeadlineAt = originalDeadlineAt)
        val firstDeadlineAt = now.plusDays(14)
        val secondDeadlineAt = now.plusDays(21)
        admin.extendDeadline(brand.token, firstDeadlineAt)
        clock.advance(1, TimeUnit.MINUTES)
        admin.extendDeadline(brand.token, secondDeadlineAt)

        val deadline = admin.getDeadline(brand.token).deadline!!

        with(deadline) {
            assertThat(program).isEqualTo(MSRP_ENFORCEMENT)
            assertThat(deadlineAt).isEqualTo(secondDeadlineAt.millis)
            assertThat(source).isEqualTo(STORED)
            assertThat(extensions.map { it.previousDeadlineAt to it.newDeadlineAt }).containsExactly(
                firstDeadlineAt.millis to secondDeadlineAt.millis,
                originalDeadlineAt.millis to firstDeadlineAt.millis,
            )
        }
        assertThat(deadline.extensions).allSatisfy { extension ->
            assertThat(extension.reason).isEqualTo(REASON)
            assertThat(extension.grantedByUserToken).isEqualTo(admin.basicUser.token)
            assertThat(extension.grantedByName).isNotNull()
            assertThat(extension.createdAt).isNotNull()
        }
    }

    @Test
    fun `returns a derived deadline for an unstamped Amazon cycle`() {
        createOpenCycleWithStampedIssue(PricingProgram.AMAZON_ENFORCEMENT, actionDeadlineAt = null)

        val deadline = admin.getDeadline(brand.token).deadline!!

        with(deadline) {
            assertThat(program).isEqualTo(AMAZON_ENFORCEMENT)
            assertThat(deadlineAt).isEqualTo(originalDeadlineAt.millis)
            assertThat(source).isEqualTo(DERIVED)
            assertThat(extensions).isEmpty()
        }
    }

    @Test
    fun `returns the program without a deadline before one is set`() {
        cycleTestHelper.createCycle(
            brandToken = brand.token,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = readyForActionsAt,
        )

        val deadline = admin.getDeadline(brand.token).deadline!!

        with(deadline) {
            assertThat(program).isEqualTo(MSRP_ENFORCEMENT)
            assertThat(deadlineAt).isNull()
            assertThat(source).isNull()
            assertThat(extensions).isEmpty()
        }
    }

    @Test
    fun `leaves out extensions granted in a closed cycle`() {
        val closedCycleToken = cycleTestHelper.createCycle(
            brandToken = brand.token,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = now.minusDays(60),
            actionDeadlineAt = now.minusDays(50),
            windowEnd = now.minusDays(40),
        )
        createExtension(closedCycleToken, previousDeadlineAt = now.minusDays(52), newDeadlineAt = now.minusDays(50))
        createOpenCycleWithStampedIssue(PricingProgram.MSRP_ENFORCEMENT, actionDeadlineAt = originalDeadlineAt)

        val deadline = admin.getDeadline(brand.token).deadline!!

        assertThat(deadline.extensions).isEmpty()
    }

    @Test
    fun `is forbidden without the manage pricing parity violations capability`() {
        admin.withCapabilityRemoved(CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS) {
            assertThatThrownBy {
                admin.getDeadline(brand.token)
            }.isForbidden(MISSING_CAPABILITY_MESSAGE)
        }
    }

    @Test
    fun `is forbidden for a brand user session`() {
        admin.impersonate(brand)

        assertThatThrownBy {
            admin.getDeadline(brand.token)
        }.isForbidden(MISSING_CAPABILITY_MESSAGE)
    }

    private fun createOpenCycleWithStampedIssue(program: PricingProgram, actionDeadlineAt: DateTime?) {
        priceTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            capturedAt = now,
            status = PENDING,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
        )
        cycleTestHelper.createCycle(
            brandToken = brand.token,
            program = program,
            windowStart = readyForActionsAt,
            actionDeadlineAt = actionDeadlineAt,
        )
    }

    private fun createExtension(
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        previousDeadlineAt: DateTime,
        newDeadlineAt: DateTime,
    ) {
        transactor.callPrimary { session ->
            DbBrandPricingIssueDeadlineExtension.Factory.create(
                session = session,
                brandToken = brand.token,
                cycleToken = cycleToken,
                program = PricingProgram.MSRP_ENFORCEMENT,
                previousDeadlineAt = previousDeadlineAt,
                newDeadlineAt = newDeadlineAt,
                reason = REASON,
                grantedByUserToken = Token.generate(),
            )
        }
    }
}

private fun AdminUserTester.getDeadline(brandToken: Token<BRAND>): GetPricingEnforcementDeadlineResponse {
    return action<PricingEnforcementDeadlinesAction>().getPricingEnforcementDeadline(brandToken)
}

private fun AdminUserTester.extendDeadline(brandToken: Token<BRAND>, newDeadlineAt: DateTime) {
    action<PricingEnforcementDeadlinesAction>().extendPricingEnforcementDeadline(
        brandToken,
        ExtendPricingEnforcementDeadlineRequest(newDeadlineAt = newDeadlineAt.millis, reason = REASON),
    )
}
