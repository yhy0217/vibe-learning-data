package com.faire.catalogs.pricing_parity.brand_admin

import com.faire.api.isForbidden
import com.faire.api.isNotFound
import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.BrandPricingIssueCycleTestHelper
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedback
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssue
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.persistence.pricing_parity.price_violation.DbCatalogProductOptionPriceViolation
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAudit
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAuditAppeal
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.PrimaryOnlyTransactor
import com.faire.catalogs.pricing_parity.brand_admin.endpoint.ListCycleIssuesAction
import com.faire.catalogs.pricing_parity.brand_admin.service.CycleIssueLoader
import com.faire.catalogs.pricing_parity.brand_admin.service.ListCycleIssuesService
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT_APPEAL
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_OPTION_PRICE_VIOLATION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.event.ReplicatedEntityWriteEnforcer
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.misk.authentication.FaireAuthModule
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.products.PricingViolationAuditAppealEvent
import com.faire.products.PricingViolationAuditEvent
import com.faire.products.ProductOptionPriceViolationEvent
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.AppealDecision
import com.faire.proto.pricing_parity.AppealType
import com.faire.proto.pricing_parity.PricingReviewState
import com.faire.proto.pricing_parity.ResolutionType
import com.faire.proto.pricing_parity.VerificationType
import com.faire.proto.pricing_parity.ViolationState
import com.faire.proto.pricing_parity.admin.CycleIssueStatusEnum.CycleIssueStatus
import com.faire.proto.pricing_parity.admin.ListCycleIssuesResponse
import com.faire.proto.pricing_parity.admin.StatusCount
import com.faire.proto.product.PriceRegion
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val MISSING_CAPABILITY_MESSAGE = "Missing capabilities: [MANAGE_PRICING_PARITY_VIOLATIONS]"
private val REFERENCE_PRICE = FaireMoney(amountCents = 1_000L, currency = "USD")

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class ListCycleIssuesActionTest {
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
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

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
    fun `lists an MSRP cycle's issues in every status, open first, with counts over the whole cycle`() {
        val actionDeadlineAt = now.plusDays(7)
        val cycleToken = createMsrpCycle(firstCaptureAt = now.minusDays(3), actionDeadlineAt = actionDeadlineAt)
        val pending = createMsrpIssue(ProductUniverseProductOptionPriceStatus.PENDING)
        val appealed = createMsrpIssue(ProductUniverseProductOptionPriceStatus.APPEALED)
        val resolved = createMsrpIssue(ProductUniverseProductOptionPriceStatus.RESOLVED)
        val rejected = createMsrpIssue(ProductUniverseProductOptionPriceStatus.REJECTED)
        createMsrpIssue(ProductUniverseProductOptionPriceStatus.PENDING, capturedAt = now.minusDays(4))
        createMsrpIssue(
            ProductUniverseProductOptionPriceStatus.PENDING,
            issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
        )
        createMsrpIssue(ProductUniverseProductOptionPriceStatus.PENDING, brandToken = serviceEventFixture.createBrand().token)
        createMsrpIssue(ProductUniverseProductOptionPriceStatus.PENDING, isEgregious = false)
        createMsrpIssue(ProductUniverseProductOptionPriceStatus.PENDING, isEgregious = null)
        createMsrpIssue(
            ProductUniverseProductOptionPriceStatus.PENDING,
            source = ProductUniverseProductOptionPriceSource.AMAZON,
        )

        val response = admin.listCycleIssues(cycleToken)

        assertThat(response.issues.take(2).map { it.optionPriceToken }).containsExactlyInAnyOrder(pending.id, appealed.id)
        assertThat(response.issues.drop(2).map { it.optionPriceToken }).containsExactlyInAnyOrder(resolved.id, rejected.id)
        assertThat(response.issues.associate { it.optionPriceToken to (it.status to it.isOpen) }).isEqualTo(
            mapOf(
                pending.id to (CycleIssueStatus.ACTION_REQUIRED to true),
                appealed.id to (CycleIssueStatus.APPEALED to true),
                resolved.id to (CycleIssueStatus.RESOLVED to false),
                rejected.id to (CycleIssueStatus.DISMISSED to false),
            ),
        )
        with(response.issues.single { it.optionPriceToken == rejected.id }) {
            assertThat(rawStatus).isEqualTo(ProductUniverseProductOptionPriceStatus.REJECTED.name)
            assertThat(referencePrice).isEqualTo(REFERENCE_PRICE)
            assertThat(referenceSource).isEqualTo("BRAND_WEBSITE")
            assertThat(referenceCapturedAt).isEqualTo(now.minusDays(2).millis)
            assertThat(isEgregious).isTrue()
            assertThat(issueType).isEqualTo(ProductUniverseProductOptionPriceIssueType.OVERPRICED.name)
            assertThat(deadlineAt).isNull()
            assertThat(wspViolationToken).isNull()
        }
        assertThat(response.issues.single { it.optionPriceToken == pending.id }.deadlineAt)
            .isEqualTo(actionDeadlineAt.millis)
        with(response.counts!!) {
            assertThat(totalCount).isEqualTo(4L)
            assertThat(openCount).isEqualTo(2L)
            assertThat(countsByStatus).containsExactlyInAnyOrder(
                StatusCount(status = CycleIssueStatus.ACTION_REQUIRED, count = 1L),
                StatusCount(status = CycleIssueStatus.APPEALED, count = 1L),
                StatusCount(status = CycleIssueStatus.RESOLVED, count = 1L),
                StatusCount(status = CycleIssueStatus.DISMISSED, count = 1L),
            )
        }
        assertCountedInSqlAsListed(cycleToken, response)
    }

    @Test
    fun `links an MSRP issue to its newest appeal`() {
        val cycleToken = createMsrpCycle(firstCaptureAt = now.minusDays(3))
        val appealed = createMsrpIssue(ProductUniverseProductOptionPriceStatus.APPEALED)
        createMsrpIssue(ProductUniverseProductOptionPriceStatus.PENDING)
        linkAppeal(appealed, appealedAt = now.minusDays(1), decision = CatalogMsrpAppealDecision.REJECTED)
        val newestAppealToken = linkAppeal(appealed, appealedAt = now)

        val issues = admin.listCycleIssues(cycleToken).issues

        assertThat(issues.associate { it.optionPriceToken to it.msrpAppealToken })
            .containsEntry(appealed.id, newestAppealToken.id)
            .containsValue(null)
    }

    @Test
    fun `filters by status and pages through the matching issues while counting the whole cycle`() {
        val cycleToken = createMsrpCycle(firstCaptureAt = now.minusDays(3))
        createMsrpIssue(ProductUniverseProductOptionPriceStatus.PENDING)
        val resolved = createMsrpIssue(ProductUniverseProductOptionPriceStatus.RESOLVED)
        val stale = createMsrpIssue(ProductUniverseProductOptionPriceStatus.STALE)

        val filtered = admin.listCycleIssues(
            cycleToken,
            statuses = listOf(CycleIssueStatus.RESOLVED, CycleIssueStatus.STALE),
        )
        val secondPage = admin.listCycleIssues(cycleToken, page = 2, pageSize = 2)
        val farPastTheEnd = admin.listCycleIssues(cycleToken, page = Int.MAX_VALUE, pageSize = 2)

        assertThat(filtered.issues.map { it.optionPriceToken }).containsExactlyInAnyOrder(resolved.id, stale.id)
        assertThat(filtered.paginationData!!.totalResults).isEqualTo(2L)
        assertThat(filtered.counts!!.totalCount).isEqualTo(3L)
        assertThat(secondPage.issues).hasSize(1)
        assertThat(farPastTheEnd.issues).isEmpty()
        with(secondPage.paginationData!!) {
            assertThat(pageNumber).isEqualTo(2L)
            assertThat(pageSize).isEqualTo(2L)
            assertThat(totalResults).isEqualTo(3L)
            assertThat(pageCount).isEqualTo(2L)
        }
    }

    @Test
    fun `a closed batch cycle lists issues captured until it closed, past its last recorded capture`() {
        val cycleToken = createMsrpCycle(
            firstCaptureAt = now.minusDays(5),
            lastCaptureAt = now.minusDays(3),
            windowEnd = now.minusDays(1),
        )
        val firstBatch = createMsrpIssue(ProductUniverseProductOptionPriceStatus.PENDING, capturedAt = now.minusDays(4))
        val laterBatch = createMsrpIssue(ProductUniverseProductOptionPriceStatus.PENDING, capturedAt = now.minusDays(2))
        createMsrpIssue(ProductUniverseProductOptionPriceStatus.PENDING, capturedAt = now)

        val response = admin.listCycleIssues(cycleToken)

        assertThat(response.issues.map { it.optionPriceToken }).containsExactlyInAnyOrder(firstBatch.id, laterBatch.id)
        assertCountedInSqlAsListed(cycleToken, response)
    }

    @Test
    fun `a cycle without a capture range lists the issues ready for action within its window`() {
        val cycleToken = createMsrpCycle(
            firstCaptureAt = null,
            windowStart = now.minusDays(5),
            windowEnd = now.minusDays(1),
        )
        val inWindow = createMsrpIssue(
            ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = now.minusDays(3),
        )
        createMsrpIssue(ProductUniverseProductOptionPriceStatus.PENDING, readyForActionsAt = now)

        val response = admin.listCycleIssues(cycleToken)

        assertThat(response.issues.map { it.optionPriceToken }).containsExactly(inWindow.id)
        assertCountedInSqlAsListed(cycleToken, response)
    }

    @Test
    fun `lists a WSP cycle's violations, counting one resolved by an approved appeal as closed`() {
        val auditToken = Token.generate<PRICING_VIOLATION_AUDIT>()
        val auditDeadlineAt = now.plusDays(8)
        saveAudit(auditToken, deadlineAt = auditDeadlineAt)
        val needsReview = saveViolation(auditToken, ViolationState.NEEDS_REVIEW)
        val delisted = saveViolation(auditToken, ViolationState.DELISTED)
        val appealed = saveViolation(auditToken, ViolationState.RESOLVED, ResolutionType.APPEALED)
        saveViolation(Token.generate(), ViolationState.NEEDS_REVIEW)
        val appealToken = saveAppeal(auditToken, AppealDecision.APPROVED)
        val cycleToken = cycleTestHelper.createCycle(
            brandToken = brand.token,
            program = PricingProgram.WSP_ENFORCEMENT,
            windowStart = now.minusDays(1),
            sourceAuditToken = auditToken,
        )

        val response = admin.listCycleIssues(cycleToken)

        assertThat(response.issues.associate { it.wspViolationToken to (it.status to it.isOpen) }).isEqualTo(
            mapOf(
                needsReview.id to (CycleIssueStatus.ACTION_REQUIRED to true),
                delisted.id to (CycleIssueStatus.DELISTED to true),
                appealed.id to (CycleIssueStatus.RESOLVED to false),
            ),
        )
        assertThat(response.issues.last().wspViolationToken).isEqualTo(appealed.id)
        assertThat(response.issues).allSatisfy { issue ->
            assertThat(issue.wspAppealToken).isEqualTo(appealToken.id)
            assertThat(issue.referencePrice).isEqualTo(REFERENCE_PRICE)
            assertThat(issue.referenceSource).isEqualTo(VerificationType.CROSS_PLATFORM.name)
            assertThat(issue.optionPriceToken).isNull()
        }
        with(response.issues.single { it.wspViolationToken == appealed.id }) {
            assertThat(rawStatus).isEqualTo(ViolationState.RESOLVED.name)
            assertThat(resolvedAt).isEqualTo(now.millis)
            assertThat(deadlineAt).isNull()
        }
        assertThat(response.issues.single { it.wspViolationToken == needsReview.id }.deadlineAt)
            .isEqualTo(auditDeadlineAt.millis)
        assertThat(response.counts!!.openCount).isEqualTo(2L)
        assertCountedInSqlAsListed(cycleToken, response)
    }

    @Test
    fun `reads cycle issues from the primary`() {
        val cycleToken = createMsrpCycle(firstCaptureAt = now.minusDays(3))
        val resolved = createMsrpIssue(ProductUniverseProductOptionPriceStatus.RESOLVED)
        val primaryOnlyTransactor = PrimaryOnlyTransactor(transactor)
        val service = ListCycleIssuesService(primaryOnlyTransactor)

        val response = service.list(
            brandToken = brand.token,
            cycleToken = cycleToken,
            statuses = setOf(),
            pageNumber = 1,
            pageSize = 20,
        )

        assertThat(primaryOnlyTransactor.primaryReadCount).isEqualTo(1)
        with(response.issues.single()) {
            assertThat(optionPriceToken).isEqualTo(resolved.id)
            assertThat(status).isEqualTo(CycleIssueStatus.RESOLVED)
        }
    }

    @Test
    fun `is not found for another brand's cycle or an unknown cycle`() {
        val otherBrandCycleToken = cycleTestHelper.createCycle(
            brandToken = serviceEventFixture.createBrand().token,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = now,
        )

        assertThatThrownBy { admin.listCycleIssues(otherBrandCycleToken) }.isNotFound()
        assertThatThrownBy { admin.listCycleIssues(Token.generate()) }.isNotFound()
    }

    @Test
    fun `is forbidden without the manage pricing parity violations capability`() {
        val cycleToken = createMsrpCycle(firstCaptureAt = now.minusDays(3))

        admin.withCapabilityRemoved(CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS) {
            assertThatThrownBy { admin.listCycleIssues(cycleToken) }.isForbidden(MISSING_CAPABILITY_MESSAGE)
        }
    }

    private fun assertCountedInSqlAsListed(
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        response: ListCycleIssuesResponse,
    ) {
        val counted = transactor.callReplicaReadOnly { session ->
            CycleIssueLoader.countIssues(session, BrandPricingIssueCycleQueries.findByToken(session, cycleToken)).counts
        }
        assertThat(counted).isEqualTo(response.counts)
    }

    private fun createMsrpCycle(
        firstCaptureAt: DateTime?,
        lastCaptureAt: DateTime? = firstCaptureAt,
        windowStart: DateTime = now.minusDays(1),
        windowEnd: DateTime? = null,
        actionDeadlineAt: DateTime? = null,
    ): Token<BRAND_PRICING_ISSUE_CYCLE> = cycleTestHelper.createCycle(
        brandToken = brand.token,
        program = PricingProgram.MSRP_ENFORCEMENT,
        windowStart = windowStart,
        windowEnd = windowEnd,
        actionDeadlineAt = actionDeadlineAt,
        firstCaptureAt = firstCaptureAt,
        lastCaptureAt = lastCaptureAt,
    )

    private fun createMsrpIssue(
        status: ProductUniverseProductOptionPriceStatus,
        capturedAt: DateTime = now.minusDays(2),
        readyForActionsAt: DateTime? = now.minusDays(1),
        issueType: ProductUniverseProductOptionPriceIssueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
        brandToken: Token<BRAND> = brand.token,
        source: ProductUniverseProductOptionPriceSource = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
        isEgregious: Boolean? = true,
    ): Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE> = priceTestHelper.createPricingIssueTokens(
        brandToken = brandToken,
        capturedAt = capturedAt,
        status = status,
        referenceMsrp = REFERENCE_PRICE,
        source = source,
        issueType = issueType,
        isEgregious = isEgregious,
        readyForActionsAt = readyForActionsAt,
    ).single()

    private fun linkAppeal(
        priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        appealedAt: DateTime,
        decision: CatalogMsrpAppealDecision? = null,
    ): Token<MSRP_REVIEW_AUDIT_APPEAL> {
        clock.setNow(appealedAt)
        return transactor.callPrimary { session ->
            val feedback = feedbackFactory.create(
                session = session,
                brandToken = brand.token,
                userToken = Token.generate(),
                reasons = listOf(CatalogMispricingResolutionReason.DETECTED_WEBSITE_PRICES_NOT_ACCURATE),
            )
            feedbackIssueFactory.create(
                session = session,
                mispricingResolutionFeedbackToken = feedback.token,
                productUniverseProductOptionPriceToken = priceToken,
            )
            val appeal = appealFactory.create(
                session = session,
                brandToken = brand.token,
                mispricingResolutionFeedbackToken = feedback.token,
            )
            decision?.let { appealDecision ->
                appeal.setDecision(
                    session = session,
                    decision = appealDecision,
                    decidedByUserToken = Token.generate(),
                    adminComment = null,
                    decidedAt = appealedAt,
                )
            }
            appeal.token
        }
    }

    private fun saveAudit(auditToken: Token<PRICING_VIOLATION_AUDIT>, deadlineAt: DateTime) {
        val event = PricingViolationAuditEvent(
            token = auditToken,
            version = 1L,
            brandToken = brand.token,
            documentToken = null,
            catalogVerificationCheckToken = null,
            deadlineAt = deadlineAt,
            dsPartition = now,
            impressionsRank = null,
            reviewState = PricingReviewState.BRAND_OUTREACH,
            brandOutreachSentAt = now,
            comment = "",
            thirdPartySource = null,
            verificationType = VerificationType.CROSS_PLATFORM,
            hasEscalatedProducts = false,
            isPausedInReviewQueue = false,
            reviewSecondBatch = false,
            pricingVerifiedAt = null,
            numPricingReviewProductsIndicatingViolation = 1L,
            isSilent = false,
            createdAt = now,
            updatedAt = now,
        )
        saveReplicatedEntity { session ->
            val dbAudit = DbCatalogPricingViolationAudit()
            dbAudit.initialize(session, event)
            dbAudit.sync(event)
            session.save(dbAudit)
        }
    }

    private fun saveViolation(
        auditToken: Token<PRICING_VIOLATION_AUDIT>,
        violationState: ViolationState,
        resolutionType: ResolutionType? = null,
    ): Token<PRODUCT_OPTION_PRICE_VIOLATION> {
        val violationToken = Token.generate<PRODUCT_OPTION_PRICE_VIOLATION>()
        val event = ProductOptionPriceViolationEvent(
            token = violationToken,
            productToken = Token.generate<PRODUCT>(),
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            priceRegion = PriceRegion.USA,
            resolvedAt = now.takeIf { violationState == ViolationState.RESOLVED },
            firstDelistedAt = null,
            resolutionType = resolutionType,
            violationState = violationState,
            targetPrice = REFERENCE_PRICE,
            sourceProductLink = null,
            pricingViolationAuditToken = auditToken,
            createdAt = now,
            updatedAt = now,
        )
        saveReplicatedEntity { session ->
            val dbViolation = DbCatalogProductOptionPriceViolation()
            dbViolation.initialize(session, event)
            dbViolation.sync(event)
            session.save(dbViolation)
        }
        return violationToken
    }

    private fun saveAppeal(
        auditToken: Token<PRICING_VIOLATION_AUDIT>,
        appealDecision: AppealDecision,
    ): Token<PRICING_VIOLATION_AUDIT_APPEAL> {
        val appealToken = Token.generate<PRICING_VIOLATION_AUDIT_APPEAL>()
        val event = PricingViolationAuditAppealEvent(
            token = appealToken,
            version = 1L,
            adminToken = null,
            pricingViolationAuditToken = auditToken,
            appealType = AppealType.OTHER,
            appealOtherNote = null,
            appealDecision = appealDecision,
            adminNote = null,
            respondedAt = now,
            appealResolutionReason = null,
            createdAt = now,
            updatedAt = now,
        )
        saveReplicatedEntity { session ->
            val dbAppeal = DbCatalogPricingViolationAuditAppeal()
            dbAppeal.initialize(session, event)
            dbAppeal.sync(event)
            session.save(dbAppeal)
        }
        return appealToken
    }

    private fun saveReplicatedEntity(save: (WriteSession) -> Unit) {
        replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("MAR-819") {
            transactor.callPrimary { session -> save(session) }
        }
    }

    private fun AdminUserTester.listCycleIssues(
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        statuses: List<CycleIssueStatus>? = null,
        page: Int? = null,
        pageSize: Int? = null,
    ): ListCycleIssuesResponse = action<ListCycleIssuesAction>().listCycleIssues(
        brandToken = brand.token,
        cycleToken = cycleToken,
        statuses = statuses,
        pageNumber = page,
        pageSize = pageSize,
    )
}
