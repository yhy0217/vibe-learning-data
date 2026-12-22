package com.faire.catalogs.pricing_parity.mispricing
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedback
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssue
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.service.MsrpDownrankEligibilityResolver
import com.faire.catalogs.pricing_parity.listMispricingIssues
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.proto.data.Product
import com.faire.proto.data.product.pricing.ListMispricingIssuesFilters.EgregiousFilter
import com.faire.proto.data.product.pricing.MispricingIssue
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val DEADLINE_DAYS = 10

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class ListMispricingIssuesDownrankEligibilityActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var pricingIssueTestHelper: ProductUniverseProductOptionPriceTestHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var feedbackFactory: DbCatalogMispricingResolutionFeedback.Factory

    @Inject
    private lateinit var feedbackIssueFactory: DbCatalogMispricingResolutionFeedbackIssue.Factory

    @Inject
    private lateinit var appealFactory: DbCatalogMsrpViolationAppeal.Factory

    @Inject
    private lateinit var cycleFactory: DbBrandPricingIssueCycle.Factory

    private lateinit var brand: BrandEvent
    private lateinit var product: Product
    private lateinit var brandUserTester: BrandUserTester

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        product = testScenario.product
        brandUserTester = testScenario.brandUser
    }

    @Test
    fun `isDownrankEligible is false for egregious appeal submitted before deadline viewed before deadline`() {
        val readyForActionsAt = clock.currentDateTime().minusDays(5)
        val deadline = readyForActionsAt.plusDays(DEADLINE_DAYS)
        val appealSubmittedAt = deadline.minusDays(1)
        val viewAt = deadline.minusHours(1)

        val issue = createAndListMispricingIssue(
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
            appealSubmittedAt = appealSubmittedAt,
            viewAt = viewAt,
        )

        assertDownrankEligibilityWireAgreesWithResolver(
            issue = issue,
            isEgregious = true,
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            readyForActionsAt = readyForActionsAt,
            appealSubmittedAt = appealSubmittedAt,
            now = viewAt,
            expectedIsDownrankEligible = false,
        )
        assertThat(issue.appealSubmittedAt).isEqualTo(appealSubmittedAt.millis)
    }

    @Test
    fun `isDownrankEligible is false for egregious appeal submitted before deadline viewed after deadline`() {
        val readyForActionsAt = clock.currentDateTime().minusDays(5)
        val deadline = readyForActionsAt.plusDays(DEADLINE_DAYS)
        val appealSubmittedAt = deadline.minusDays(1)
        val viewAt = deadline.plusDays(2)

        val issue = createAndListMispricingIssue(
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
            appealSubmittedAt = appealSubmittedAt,
            viewAt = viewAt,
        )

        assertDownrankEligibilityWireAgreesWithResolver(
            issue = issue,
            isEgregious = true,
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            readyForActionsAt = readyForActionsAt,
            appealSubmittedAt = appealSubmittedAt,
            now = viewAt,
            expectedIsDownrankEligible = false,
        )
        assertThat(issue.appealSubmittedAt).isEqualTo(appealSubmittedAt.millis)
    }

    @Test
    fun `isDownrankEligible is true for egregious appeal submitted after deadline`() {
        val readyForActionsAt = clock.currentDateTime().minusDays(20)
        val deadline = readyForActionsAt.plusDays(DEADLINE_DAYS)
        val appealSubmittedAt = deadline.plusDays(2)
        val viewAt = appealSubmittedAt.plusDays(1)

        val issue = createAndListMispricingIssue(
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
            appealSubmittedAt = appealSubmittedAt,
            viewAt = viewAt,
        )

        assertDownrankEligibilityWireAgreesWithResolver(
            issue = issue,
            isEgregious = true,
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            readyForActionsAt = readyForActionsAt,
            appealSubmittedAt = appealSubmittedAt,
            now = viewAt,
            expectedIsDownrankEligible = true,
        )
        assertThat(issue.appealSubmittedAt).isEqualTo(appealSubmittedAt.millis)
    }

    @Test
    fun `isDownrankEligible is false for non-egregious appealed row`() {
        val readyForActionsAt = clock.currentDateTime().minusDays(20)
        val deadline = readyForActionsAt.plusDays(DEADLINE_DAYS)
        val appealSubmittedAt = deadline.plusDays(2)
        val viewAt = appealSubmittedAt.plusDays(1)

        val issue = createAndListMispricingIssue(
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            isEgregious = false,
            readyForActionsAt = readyForActionsAt,
            appealSubmittedAt = appealSubmittedAt,
            viewAt = viewAt,
        )

        assertDownrankEligibilityWireAgreesWithResolver(
            issue = issue,
            isEgregious = false,
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            readyForActionsAt = readyForActionsAt,
            appealSubmittedAt = appealSubmittedAt,
            now = viewAt,
            expectedIsDownrankEligible = false,
        )
        assertThat(issue.appealSubmittedAt).isEqualTo(appealSubmittedAt.millis)
    }

    @Test
    fun `isDownrankEligible is true for egregious pending past deadline`() {
        val readyForActionsAt = clock.currentDateTime().minusDays(20)
        val viewAt = clock.currentDateTime()

        val issue = createAndListMispricingIssue(
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
            appealSubmittedAt = null,
            viewAt = viewAt,
        )

        assertDownrankEligibilityWireAgreesWithResolver(
            issue = issue,
            isEgregious = true,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = readyForActionsAt,
            appealSubmittedAt = null,
            now = viewAt,
            expectedIsDownrankEligible = true,
        )
        assertThat(issue.appealSubmittedAt).isNull()
    }

    @Test
    fun `isDownrankEligible is false when ready for actions at is null`() {
        val viewAt = clock.currentDateTime()

        val issue = createAndListMispricingIssue(
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = null,
            appealSubmittedAt = null,
            viewAt = viewAt,
        )

        assertDownrankEligibilityWireAgreesWithResolver(
            issue = issue,
            isEgregious = true,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = null,
            appealSubmittedAt = null,
            now = viewAt,
            expectedIsDownrankEligible = false,
        )
        assertThat(issue.appealSubmittedAt).isNull()
    }

    @Test
    fun `isDownrankEligible is false for egregious pending shielded by brand open appeal`() {
        val readyForActionsAt = clock.currentDateTime().minusDays(20)
        val deadline = readyForActionsAt.plusDays(DEADLINE_DAYS)
        val appealSubmittedAt = deadline.minusDays(1)
        val viewAt = deadline.plusDays(2)

        settingsMutator.writeSingleValue(EGREGIOUS_RESOLUTION_DEADLINE_DAYS, DEADLINE_DAYS.toLong())
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)

        val pendingPriceToken = pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            productToken = product.token!!.toToken(),
            productOptionTokens = listOf(product.options.single().token!!.toToken()),
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
        ).single()

        val otherProductToken = Token.generate<PRODUCT>()
        val appealedPriceToken = pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            productToken = otherProductToken,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
        ).single()
        linkAppeal(appealedPriceToken, appealSubmittedAt)

        clock.setNow(viewAt)

        val response = brandUserTester.listMispricingIssues(
            statuses = listOf(MispricingIssue.MispricingIssueStatus.PENDING),
            egregiousFilter = EgregiousFilter.BOTH,
        )
        val issue = response.productsWithMispricingIssues.single()
            .productOptionsWithMispricingIssue.single()
            .mispricingIssue!!

        assertThat(issue.productUniverseProductOptionPriceToken).isEqualTo(pendingPriceToken.id)
        assertDownrankEligibilityWireAgreesWithResolver(
            issue = issue,
            isEgregious = true,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = readyForActionsAt,
            appealSubmittedAt = appealSubmittedAt,
            now = viewAt,
            expectedIsDownrankEligible = false,
        )
        assertThat(issue.appealSubmittedAt).isEqualTo(appealSubmittedAt.millis)
    }

    @Test
    fun `a stored deadline on the open MSRP cycle moves the due date and keeps an overdue row from downranking`() {
        val readyForActionsAt = clock.currentDateTime().minusDays(20)
        val storedDeadline = clock.currentDateTime().plusDays(3)
        transactor.callPrimary { session ->
            cycleFactory.create(
                session = session,
                brandToken = brand.token,
                program = PricingProgram.MSRP_ENFORCEMENT,
                windowStart = readyForActionsAt,
                computedAt = readyForActionsAt,
                actionDeadlineAt = storedDeadline,
            )
        }

        val issue = createAndListMispricingIssue(
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
            appealSubmittedAt = null,
            viewAt = clock.currentDateTime(),
        )

        assertThat(issue.readyForActionsDueAt).isEqualTo(storedDeadline.millis)
        assertThat(issue.isDownrankEligible).isFalse()
    }

    @Test
    fun `a stored deadline earlier than the row's own window does not move the due date in or downrank the row`() {
        val readyForActionsAt = clock.currentDateTime().minusDays(5)
        transactor.callPrimary { session ->
            cycleFactory.create(
                session = session,
                brandToken = brand.token,
                program = PricingProgram.MSRP_ENFORCEMENT,
                windowStart = readyForActionsAt,
                computedAt = readyForActionsAt,
                actionDeadlineAt = clock.currentDateTime().minusDays(1),
            )
        }

        val issue = createAndListMispricingIssue(
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
            appealSubmittedAt = null,
            viewAt = clock.currentDateTime(),
        )

        assertThat(issue.readyForActionsDueAt).isEqualTo(readyForActionsAt.plusDays(DEADLINE_DAYS).millis)
        assertThat(issue.isDownrankEligible).isFalse()
    }

    private fun createAndListMispricingIssue(
        status: ProductUniverseProductOptionPriceStatus,
        isEgregious: Boolean?,
        readyForActionsAt: DateTime?,
        appealSubmittedAt: DateTime?,
        viewAt: DateTime,
    ): MispricingIssue {
        settingsMutator.writeSingleValue(EGREGIOUS_RESOLUTION_DEADLINE_DAYS, DEADLINE_DAYS.toLong())
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)

        val priceToken = pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            productToken = product.token!!.toToken(),
            productOptionTokens = listOf(product.options.single().token!!.toToken()),
            capturedAt = clock.currentDateTime(),
            status = status,
            isEgregious = isEgregious,
            readyForActionsAt = readyForActionsAt,
        ).single()

        if (appealSubmittedAt != null) {
            linkAppeal(priceToken, appealSubmittedAt)
        }

        clock.setNow(viewAt)

        val response = brandUserTester.listMispricingIssues(
            statuses = listOf(status.toListFilterStatus()),
            egregiousFilter = EgregiousFilter.BOTH,
        )
        return response.productsWithMispricingIssues.single()
            .productOptionsWithMispricingIssue.single()
            .mispricingIssue!!
    }

    private fun linkAppeal(
        priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        appealCreatedAt: DateTime,
    ) {
        val feedbackToken = transactor.callPrimary { session ->
            val feedback = feedbackFactory.create(
                session = session,
                brandToken = brand.token,
                userToken = brand.ownerUserToken!!,
                reasons = listOf(CatalogMispricingResolutionReason.DETECTED_WEBSITE_PRICES_NOT_ACCURATE),
            )
            feedbackIssueFactory.create(
                session = session,
                mispricingResolutionFeedbackToken = feedback.token,
                productUniverseProductOptionPriceToken = priceToken,
            )
            feedback.token
        }

        clock.setNow(appealCreatedAt)
        transactor.callPrimary { session ->
            appealFactory.create(
                session = session,
                brandToken = brand.token,
                mispricingResolutionFeedbackToken = feedbackToken,
            )
        }
    }

    private fun assertDownrankEligibilityWireAgreesWithResolver(
        issue: MispricingIssue,
        isEgregious: Boolean?,
        status: ProductUniverseProductOptionPriceStatus,
        readyForActionsAt: DateTime?,
        appealSubmittedAt: DateTime?,
        now: DateTime,
        expectedIsDownrankEligible: Boolean,
    ) {
        val resolverResult = MsrpDownrankEligibilityResolver.isDownrankEligible(
            isEgregious = isEgregious,
            status = status,
            deadline = readyForActionsAt?.plusDays(DEADLINE_DAYS),
            appealSubmittedAt = appealSubmittedAt,
            now = now,
        )
        assertThat(issue.isDownrankEligible).isEqualTo(resolverResult)
        assertThat(issue.isDownrankEligible).isEqualTo(expectedIsDownrankEligible)
    }
}

private fun ProductUniverseProductOptionPriceStatus.toListFilterStatus(): MispricingIssue.MispricingIssueStatus {
    return when (this) {
        ProductUniverseProductOptionPriceStatus.PENDING -> MispricingIssue.MispricingIssueStatus.PENDING
        ProductUniverseProductOptionPriceStatus.APPEALED -> MispricingIssue.MispricingIssueStatus.APPEALED
        ProductUniverseProductOptionPriceStatus.REJECTED -> MispricingIssue.MispricingIssueStatus.REJECTED
        ProductUniverseProductOptionPriceStatus.RESOLVED -> MispricingIssue.MispricingIssueStatus.RESOLVED
        ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED ->
            MispricingIssue.MispricingIssueStatus.REVIEW_REQUIRED
        ProductUniverseProductOptionPriceStatus.INVALID -> MispricingIssue.MispricingIssueStatus.INVALID
        ProductUniverseProductOptionPriceStatus.STALE -> MispricingIssue.MispricingIssueStatus.STALE
    }
}
