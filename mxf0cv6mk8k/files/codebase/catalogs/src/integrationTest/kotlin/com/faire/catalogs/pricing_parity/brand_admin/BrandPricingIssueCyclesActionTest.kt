package com.faire.catalogs.pricing_parity.brand_admin

import com.faire.api.isForbidden
import com.faire.api.isNotFound
import com.faire.brand.createBrand
import com.faire.brand.createUser
import com.faire.brands.BrandEvent
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.BrandPricingIssueCycleTestHelper
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedback
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssue
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.PrimaryOnlyTransactor
import com.faire.catalogs.pricing_parity.brand_admin.endpoint.GetBrandPricingIssueCycleAction
import com.faire.catalogs.pricing_parity.brand_admin.endpoint.ListBrandPricingIssueCyclesAction
import com.faire.catalogs.pricing_parity.brand_admin.service.CatalogVerificationCheckFetcher
import com.faire.catalogs.pricing_parity.brand_admin.service.GetBrandPricingIssueCycleService
import com.faire.catalogs.pricing_parity.brand_admin.service.ListBrandPricingIssueCyclesService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineResolver
import com.faire.catalogs.pricing_parity.issue_cycle.endpoint.PricingEnforcementDeadlinesAction
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandCycleAppealsLoader
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.misk.authentication.FaireAuthModule
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.admin.CycleAppeal
import com.faire.proto.pricing_parity.admin.CycleCloseReasonEnum
import com.faire.proto.pricing_parity.admin.CycleEvent
import com.faire.proto.pricing_parity.admin.GetBrandPricingIssueCycleResponse
import com.faire.proto.pricing_parity.admin.ListBrandPricingIssueCyclesResponse
import com.faire.proto.pricing_parity.admin.PricingProgramEnum
import com.faire.proto.pricing_parity.pricing_enforcement_deadlines.ExtendPricingEnforcementDeadlineRequest
import com.faire.settings.Settings
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.joda.time.format.ISODateTimeFormat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val EXTENSION_REASON = "Brand is waiting on a supplier price list"
private const val MISSING_CAPABILITY_MESSAGE = "Missing capabilities: [MANAGE_PRICING_PARITY_VIOLATIONS]"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPricingIssueCyclesActionTest {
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

    @Inject
    private lateinit var feedbackFactory: DbCatalogMispricingResolutionFeedback.Factory

    @Inject
    private lateinit var feedbackIssueFactory: DbCatalogMispricingResolutionFeedbackIssue.Factory

    @Inject
    private lateinit var appealFactory: DbCatalogMsrpViolationAppeal.Factory

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var deadlineResolver: MsrpEnforcementDeadlineResolver

    @Inject
    private lateinit var msrpEmailSendTrackingService: MsrpEmailSendTrackingService

    @Inject
    private lateinit var catalogVerificationCheckFetcher: CatalogVerificationCheckFetcher

    private lateinit var brand: BrandEvent
    private lateinit var admin: AdminUserTester
    private lateinit var now: DateTime

    @BeforeEach
    fun setUp() {
        brand = serviceEventFixture.createBrand()
        admin = adminUserTesterFactory.create(capabilities = setOf(CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS))
        now = clock.currentDateTime().withMillisOfSecond(0)
    }

    @Test
    fun `lists the brand's cycles newest first, invalidated ones included, filtered by program and paged`() {
        val invalidatedMsrp = createCycle(
            PricingProgram.MSRP_ENFORCEMENT,
            windowStart = now.minusDays(30),
            windowEnd = now.minusDays(20),
        )
        invalidate(invalidatedMsrp)
        val wsp = createCycle(PricingProgram.WSP_ENFORCEMENT, windowStart = now.minusDays(15), windowEnd = now.minusDays(10))
        val newestMsrp = createCycle(PricingProgram.MSRP_ENFORCEMENT, windowStart = now.minusDays(5))
        createPendingMsrpIssue(readyForActionsAt = now.minusDays(4))
        cycleTestHelper.createCycle(
            brandToken = serviceEventFixture.createBrand().token,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = now,
        )

        val all = admin.listCycles()
        val msrpOnly = admin.listCycles(programs = listOf(PricingProgramEnum.PricingProgram.MSRP_ENFORCEMENT))
        val secondPage = admin.listCycles(page = 2, pageSize = 2)
        val unknownOnly = admin.listCycles(programs = listOf(PricingProgramEnum.PricingProgram.PRICING_PROGRAM_UNKNOWN))

        assertThat(all.cycles.map { it.token }).containsExactly(newestMsrp.id, wsp.id, invalidatedMsrp.id)
        assertThat(all.cycles.map { it.isOpen }).containsExactly(true, false, false)
        assertThat(all.cycles.single { it.token == invalidatedMsrp.id }.closeReason)
            .isEqualTo(CycleCloseReasonEnum.CycleCloseReason.INVALIDATED)
        assertThat(all.cycles.map { it.issueCounts!!.totalCount to it.issueCounts!!.openCount })
            .containsExactly(1L to 1L, 0L to 0L, 0L to 0L)
        assertThat(msrpOnly.cycles.map { it.token }).containsExactly(newestMsrp.id, invalidatedMsrp.id)
        assertThat(msrpOnly.paginationData!!.totalResults).isEqualTo(2L)
        assertThat(secondPage.cycles.map { it.token }).containsExactly(invalidatedMsrp.id)
        assertThat(unknownOnly.cycles).isEmpty()
        assertThat(unknownOnly.paginationData!!.totalResults).isEqualTo(0L)
        with(secondPage.paginationData!!) {
            assertThat(pageNumber).isEqualTo(2L)
            assertThat(pageSize).isEqualTo(2L)
            assertThat(totalResults).isEqualTo(3L)
            assertThat(pageCount).isEqualTo(2L)
        }
    }

    @Test
    fun `shows an open MSRP cycle's extended deadline and its activity`() {
        val windowStart = now.minusDays(1)
        val stampedDeadlineAt = now.plusDays(7)
        createPendingMsrpIssue(readyForActionsAt = windowStart)
        val cycleToken = cycleTestHelper.createCycle(
            brandToken = brand.token,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = windowStart,
            actionDeadlineAt = stampedDeadlineAt,
        )
        val extendedDeadlineAt = now.plusDays(14)
        admin.extendDeadline(extendedDeadlineAt)

        val response = admin.getCycle(cycleToken)

        with(response.cycle!!) {
            assertThat(token).isEqualTo(cycleToken.id)
            assertThat(program).isEqualTo(PricingProgramEnum.PricingProgram.MSRP_ENFORCEMENT)
            assertThat(isOpen).isTrue()
            assertThat(issueCounts!!.totalCount).isEqualTo(1L)
            assertThat(issueCounts!!.openCount).isEqualTo(1L)
        }
        with(response.deadline!!) {
            assertThat(actionDeadlineAt).isEqualTo(extendedDeadlineAt.millis)
            assertThat(originalDeadlineAt).isEqualTo(stampedDeadlineAt.millis)
            assertThat(canChange).isTrue()
            assertThat(earliestAllowedDeadlineAt).isEqualTo(stampedDeadlineAt.millis)
            assertThat(latestAllowedDeadlineAt).isEqualTo(extendedDeadlineAt.plusYears(1).millis)
            assertThat(changes).singleElement().satisfies({ change ->
                assertThat(change.previousDeadlineAt).isEqualTo(stampedDeadlineAt.millis)
                assertThat(change.newDeadlineAt).isEqualTo(extendedDeadlineAt.millis)
                assertThat(change.reason).isEqualTo(EXTENSION_REASON)
                assertThat(change.changedByUserToken).isEqualTo(admin.basicUser.token)
            })
        }
        assertThat(response.events.map { it.type }).containsExactly(
            CycleEvent.Type.CYCLE_OPENED,
            CycleEvent.Type.DEADLINE_SET,
            CycleEvent.Type.DEADLINE_CHANGED,
        )
    }

    @Test
    fun `leaves the deadline out of the activity while an open cycle's deadline is only derived`() {
        val windowStart = now.minusDays(1)
        createPendingMsrpIssue(readyForActionsAt = windowStart)
        val cycleToken = createCycle(PricingProgram.MSRP_ENFORCEMENT, windowStart = windowStart)

        val response = admin.getCycle(cycleToken)

        assertThat(response.deadline!!.actionDeadlineAt).isNotNull()
        assertThat(response.events.map { it.type }).containsExactly(CycleEvent.Type.CYCLE_OPENED)
    }

    @Test
    fun `shows the stored deadline in the activity when the effective deadline differs`() {
        val windowStart = now.minusDays(1)
        val stampedDeadlineAt = now.plusHours(2)
        createPendingMsrpIssue(readyForActionsAt = windowStart)
        val cycleToken = cycleTestHelper.createCycle(
            brandToken = brand.token,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = windowStart,
            actionDeadlineAt = stampedDeadlineAt,
        )

        val response = admin.getCycle(cycleToken)

        assertThat(response.deadline!!.actionDeadlineAt).isNotEqualTo(stampedDeadlineAt.millis)
        assertThat(response.events.single { it.type == CycleEvent.Type.DEADLINE_SET }.detail)
            .isEqualTo(ISODateTimeFormat.date().withZone(DateTimeZone.UTC).print(stampedDeadlineAt))
    }

    @Test
    fun `shows an open MSRP cycle's appeal and its events, and flags the open appeal on the list row`() {
        val windowStart = now.minusDays(1)
        val issueTokens = createPendingMsrpIssue(readyForActionsAt = windowStart)
        val cycleToken = createCycle(PricingProgram.MSRP_ENFORCEMENT, windowStart = windowStart)
        val appealToken = createMsrpAppeal(issueTokens)

        val pendingRow = admin.listCycles().cycles.single()
        val deciderToken = serviceEventFixture.createUser(firstName = "Ada", lastName = "Reviewer").token
        clock.advance(1, TimeUnit.HOURS)
        val decidedAt = clock.currentDateTime()
        transactor.callPrimary { session ->
            MsrpViolationAppealQueries.findByToken(session, appealToken).setDecision(
                session = session,
                decision = CatalogMsrpAppealDecision.APPROVED,
                decidedByUserToken = deciderToken,
                adminComment = null,
                decidedAt = decidedAt,
            )
        }

        val response = admin.getCycle(cycleToken)

        assertThat(pendingRow.hasOpenAppeal).isTrue()
        assertThat(response.cycle!!.hasOpenAppeal).isFalse()
        assertThat(response.appeals).singleElement().satisfies({ appeal ->
            assertThat(appeal.msrpAppealToken).isEqualTo(appealToken.id)
            assertThat(appeal.cycleToken).isEqualTo(cycleToken.id)
            assertThat(appeal.status).isEqualTo(CycleAppeal.Status.APPROVED)
            assertThat(appeal.decidedByName).isEqualTo("Ada Reviewer")
        })
        assertThat(response.events.filter { it.type == CycleEvent.Type.APPEAL_DECIDED }).singleElement()
            .satisfies({ event ->
                assertThat(event.occurredAt).isEqualTo(decidedAt.millis)
                assertThat(event.actorName).isEqualTo("Ada Reviewer")
                assertThat(event.appealStatus).isEqualTo(CycleAppeal.Status.APPROVED)
            })
        assertThat(response.events.single { it.type == CycleEvent.Type.APPEAL_SUBMITTED }.detail)
            .isEqualTo("1 product option")
    }

    @Test
    fun `shows a closed WSP cycle without a deadline`() {
        val windowStart = now.minusDays(15)
        val closedAt = now.minusDays(10)
        val cycleToken = createCycle(PricingProgram.WSP_ENFORCEMENT, windowStart = windowStart, windowEnd = closedAt)

        val response = admin.getCycle(cycleToken)

        with(response.cycle!!) {
            assertThat(program).isEqualTo(PricingProgramEnum.PricingProgram.WSP_ENFORCEMENT)
            assertThat(isOpen).isFalse()
            assertThat(windowEnd).isEqualTo(closedAt.millis)
        }
        assertThat(response.deadline).isNull()
        assertThat(response.events.map { it.type to it.occurredAt }).containsExactly(
            CycleEvent.Type.CYCLE_OPENED to windowStart.millis,
            CycleEvent.Type.CYCLE_CLOSED to closedAt.millis,
        )
    }

    @Test
    fun `get cycle reads from the primary after extending the deadline`() {
        val windowStart = now.minusDays(1)
        val stampedDeadlineAt = now.plusDays(7)
        createPendingMsrpIssue(readyForActionsAt = windowStart)
        val cycleToken = cycleTestHelper.createCycle(
            brandToken = brand.token,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = windowStart,
            actionDeadlineAt = stampedDeadlineAt,
        )
        val extendedDeadlineAt = now.plusDays(14)
        admin.extendDeadline(extendedDeadlineAt)
        val primaryOnlyTransactor = PrimaryOnlyTransactor(transactor)
        val service = GetBrandPricingIssueCycleService(
            transactor = primaryOnlyTransactor,
            clock = clock,
            settings = settings,
            brandCycleAppealsLoader = BrandCycleAppealsLoader(primaryOnlyTransactor),
            deadlineResolver = deadlineResolver,
            msrpEmailSendTrackingService = msrpEmailSendTrackingService,
            catalogVerificationCheckFetcher = catalogVerificationCheckFetcher,
        )

        val response = service.get(brandToken = brand.token, cycleToken = cycleToken)

        assertThat(primaryOnlyTransactor.primaryReadCount).isEqualTo(2)
        with(response.deadline!!) {
            assertThat(actionDeadlineAt).isEqualTo(extendedDeadlineAt.millis)
            assertThat(changes).hasSize(1)
        }
    }

    @Test
    fun `list cycles reads from the primary after deciding an appeal`() {
        val windowStart = now.minusDays(1)
        val issueTokens = createPendingMsrpIssue(readyForActionsAt = windowStart)
        val cycleToken = createCycle(PricingProgram.MSRP_ENFORCEMENT, windowStart = windowStart)
        val appealToken = createMsrpAppeal(issueTokens)
        transactor.callPrimary { session ->
            MsrpViolationAppealQueries.findByToken(session, appealToken).setDecision(
                session = session,
                decision = CatalogMsrpAppealDecision.APPROVED,
                decidedByUserToken = admin.userToken,
                adminComment = null,
                decidedAt = now,
            )
        }
        val primaryOnlyTransactor = PrimaryOnlyTransactor(transactor)
        val service = ListBrandPricingIssueCyclesService(
            transactor = primaryOnlyTransactor,
            clock = clock,
            brandCycleAppealsLoader = BrandCycleAppealsLoader(primaryOnlyTransactor),
        )

        val response = service.list(brandToken = brand.token, programs = null, pageNumber = 1, pageSize = 20)

        assertThat(primaryOnlyTransactor.primaryReadCount).isEqualTo(2)
        with(response.cycles.single()) {
            assertThat(token).isEqualTo(cycleToken.id)
            assertThat(hasOpenAppeal).isFalse()
        }
    }

    @Test
    fun `is not found for another brand's cycle or an unknown cycle`() {
        val otherBrandCycleToken = cycleTestHelper.createCycle(
            brandToken = serviceEventFixture.createBrand().token,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = now,
        )

        assertThatThrownBy { admin.getCycle(otherBrandCycleToken) }.isNotFound()
        assertThatThrownBy { admin.getCycle(Token.generate()) }.isNotFound()
    }

    @Test
    fun `is forbidden without the manage pricing parity violations capability`() {
        val cycleToken = createCycle(PricingProgram.MSRP_ENFORCEMENT, windowStart = now)

        admin.withCapabilityRemoved(CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS) {
            assertThatThrownBy { admin.listCycles() }.isForbidden(MISSING_CAPABILITY_MESSAGE)
            assertThatThrownBy { admin.getCycle(cycleToken) }.isForbidden(MISSING_CAPABILITY_MESSAGE)
        }
    }

    private fun createPendingMsrpIssue(readyForActionsAt: DateTime): List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>> =
        priceTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            capturedAt = now,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
        )

    private fun createMsrpAppeal(
        priceTokens: List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
    ): Token<MSRP_REVIEW_AUDIT_APPEAL> = transactor.callPrimary { session ->
        val feedback = feedbackFactory.create(session = session, brandToken = brand.token, userToken = Token.generate())
        for (priceToken in priceTokens) {
            feedbackIssueFactory.create(
                session = session,
                mispricingResolutionFeedbackToken = feedback.token,
                productUniverseProductOptionPriceToken = priceToken,
            )
        }
        appealFactory.create(
            session = session,
            brandToken = brand.token,
            mispricingResolutionFeedbackToken = feedback.token,
        ).token
    }

    private fun invalidate(cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>) {
        transactor.callPrimary { session ->
            BrandPricingIssueCycleQueries.findByTokenOrNull(session, cycleToken)!!.closeReason =
                BrandPricingIssueCycleCloseReason.INVALIDATED
        }
    }

    private fun createCycle(
        program: PricingProgram,
        windowStart: DateTime,
        windowEnd: DateTime? = null,
    ): Token<BRAND_PRICING_ISSUE_CYCLE> = cycleTestHelper.createCycle(
        brandToken = brand.token,
        program = program,
        windowStart = windowStart,
        windowEnd = windowEnd,
    )

    private fun AdminUserTester.listCycles(
        programs: List<PricingProgramEnum.PricingProgram>? = null,
        page: Int? = null,
        pageSize: Int? = null,
    ): ListBrandPricingIssueCyclesResponse = action<ListBrandPricingIssueCyclesAction>().listBrandPricingIssueCycles(
        brandToken = brand.token,
        programs = programs,
        pageNumber = page,
        pageSize = pageSize,
    )

    private fun AdminUserTester.getCycle(
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
    ): GetBrandPricingIssueCycleResponse = action<GetBrandPricingIssueCycleAction>().getBrandPricingIssueCycle(
        brandToken = brand.token,
        cycleToken = cycleToken,
    )

    private fun AdminUserTester.extendDeadline(newDeadlineAt: DateTime) {
        action<PricingEnforcementDeadlinesAction>().extendPricingEnforcementDeadline(
            brand.token,
            ExtendPricingEnforcementDeadlineRequest(newDeadlineAt = newDeadlineAt.millis, reason = EXTENSION_REASON),
        )
    }
}
