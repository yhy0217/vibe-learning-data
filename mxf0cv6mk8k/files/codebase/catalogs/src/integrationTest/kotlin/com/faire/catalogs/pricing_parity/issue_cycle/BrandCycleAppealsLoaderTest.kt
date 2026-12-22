package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.brand.createBrand
import com.faire.brand.createUser
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedback
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssue
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.price_violation.DbCatalogProductOptionPriceViolation
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAudit
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAuditAppeal
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.PrimaryOnlyTransactor
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandCycleAppealsLoader
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleAppeal
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleAppealKind
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleAppealStatus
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
import com.faire.common.TokenType.USER
import com.faire.core.event.ReplicatedEntityWriteEnforcer
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.products.PricingViolationAuditAppealEvent
import com.faire.products.PricingViolationAuditEvent
import com.faire.products.ProductOptionPriceViolationEvent
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.AppealDecision
import com.faire.proto.pricing_parity.AppealType
import com.faire.proto.pricing_parity.PricingReviewState
import com.faire.proto.pricing_parity.VerificationType
import com.faire.proto.pricing_parity.ViolationState
import com.faire.proto.product.PriceRegion
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val WSP_VIOLATION_COUNT = 3

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandCycleAppealsLoaderTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var loader: BrandCycleAppealsLoader

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

    @Inject
    private lateinit var cycleFactory: DbBrandPricingIssueCycle.Factory

    @Inject
    private lateinit var feedbackFactory: DbCatalogMispricingResolutionFeedback.Factory

    @Inject
    private lateinit var feedbackIssueFactory: DbCatalogMispricingResolutionFeedbackIssue.Factory

    @Inject
    private lateinit var msrpAppealFactory: DbCatalogMsrpViolationAppeal.Factory

    @Inject
    private lateinit var priceTestHelper: ProductUniverseProductOptionPriceTestHelper

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = serviceEventFixture.createBrand().token
    }

    @Test
    fun `load links MSRP and WSP appeals to their cycles with counts and leaves an MSRP appeal in an Amazon window unlinked`() {
        val earlySubmittedAt = clock.currentDateTime()
        createCycle(
            program = PricingProgram.AMAZON_ENFORCEMENT,
            windowStart = earlySubmittedAt.minusHours(1),
            windowEnd = earlySubmittedAt.plusHours(1),
        )
        val earlyAppealToken = seedMsrpAppeal(
            selectedStatuses = listOf(ProductUniverseProductOptionPriceStatus.APPEALED),
        )
        val earlyDeciderToken = Token.generate<USER>()
        decideMsrpAppeal(earlyAppealToken, CatalogMsrpAppealDecision.REJECTED, earlyDeciderToken)
        clock.advance(1, TimeUnit.DAYS)

        val auditToken = Token.generate<PRICING_VIOLATION_AUDIT>()
        saveAudit(auditToken)
        repeat(WSP_VIOLATION_COUNT) { saveViolation(auditToken) }
        val wspCycleToken = createCycle(
            program = PricingProgram.WSP_ENFORCEMENT,
            windowStart = clock.currentDateTime(),
            windowEnd = clock.currentDateTime().plusHours(1),
            sourceAuditToken = auditToken.id,
        )
        clock.advance(1, TimeUnit.DAYS)

        val msrpCycleToken = createCycle(
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = clock.currentDateTime(),
        )
        clock.advance(1, TimeUnit.HOURS)

        val msrpSubmittedAt = clock.currentDateTime()
        val msrpAppealToken = seedMsrpAppeal(
            selectedStatuses = listOf(
                ProductUniverseProductOptionPriceStatus.RESOLVED,
                ProductUniverseProductOptionPriceStatus.REJECTED,
                ProductUniverseProductOptionPriceStatus.APPEALED,
            ),
            unselectedStatuses = listOf(ProductUniverseProductOptionPriceStatus.RESOLVED),
        )
        val wspAdminToken = serviceEventFixture.createUser(firstName = "Wes", lastName = "Admin").token
        val wspAppealToken = saveWspAppeal(auditToken, adminToken = wspAdminToken)
        clock.advance(1, TimeUnit.HOURS)

        val decidedAt = clock.currentDateTime()
        val msrpDeciderToken = serviceEventFixture.createUser(firstName = "Ada", lastName = "Reviewer").token
        decideMsrpAppeal(msrpAppealToken, CatalogMsrpAppealDecision.APPROVED, msrpDeciderToken)

        val result = loader.load(brandToken)

        val msrpAppeal = CycleAppeal(
            appealToken = msrpAppealToken.id,
            kind = CycleAppealKind.MSRP,
            cycleToken = msrpCycleToken,
            status = CycleAppealStatus.APPROVED,
            submittedAt = msrpSubmittedAt,
            decidedAt = decidedAt,
            decidedByName = "Ada Reviewer",
            itemCount = 4,
            acceptedCount = 2,
        )
        val wspAppeal = CycleAppeal(
            appealToken = wspAppealToken.id,
            kind = CycleAppealKind.WSP,
            cycleToken = wspCycleToken,
            status = CycleAppealStatus.REJECTED,
            submittedAt = msrpSubmittedAt,
            decidedAt = msrpSubmittedAt,
            decidedByName = "Wes Admin",
            itemCount = WSP_VIOLATION_COUNT,
            acceptedCount = null,
        )
        val earlyAppeal = CycleAppeal(
            appealToken = earlyAppealToken.id,
            kind = CycleAppealKind.MSRP,
            cycleToken = null,
            status = CycleAppealStatus.REJECTED,
            submittedAt = earlySubmittedAt,
            decidedAt = earlySubmittedAt,
            decidedByName = null,
            itemCount = 1,
            acceptedCount = 0,
        )
        assertThat(result.appealsFor(msrpCycleToken)).containsExactly(msrpAppeal)
        assertThat(result.appealsFor(wspCycleToken)).containsExactly(wspAppeal)
        assertThat(result.unlinkedAppeals).containsExactly(earlyAppeal)
    }

    @Test
    fun `load reads appeals from the primary`() {
        val cycleToken = createCycle(
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = clock.currentDateTime().minusHours(1),
        )
        val appealToken = seedMsrpAppeal(
            selectedStatuses = listOf(ProductUniverseProductOptionPriceStatus.APPEALED),
        )
        decideMsrpAppeal(appealToken, CatalogMsrpAppealDecision.APPROVED, Token.generate())
        val primaryOnlyTransactor = PrimaryOnlyTransactor(transactor)
        val primaryOnlyLoader = BrandCycleAppealsLoader(primaryOnlyTransactor)

        val result = primaryOnlyLoader.load(brandToken)

        assertThat(primaryOnlyTransactor.primaryReadCount).isEqualTo(1)
        assertThat(result.appealsFor(cycleToken)).singleElement().satisfies({ appeal ->
            assertThat(appeal.appealToken).isEqualTo(appealToken.id)
            assertThat(appeal.status).isEqualTo(CycleAppealStatus.APPROVED)
        })
    }

    private fun createCycle(
        program: PricingProgram,
        windowStart: DateTime,
        windowEnd: DateTime? = null,
        sourceAuditToken: String? = null,
    ): Token<BRAND_PRICING_ISSUE_CYCLE> {
        return transactor.callPrimary { session ->
            cycleFactory.create(
                session = session,
                brandToken = brandToken,
                program = program,
                windowStart = windowStart,
                windowEnd = windowEnd,
                computedAt = clock.currentDateTime(),
                sourceAuditToken = sourceAuditToken,
            ).token
        }
    }

    private fun seedMsrpAppeal(
        selectedStatuses: List<ProductUniverseProductOptionPriceStatus>,
        unselectedStatuses: List<ProductUniverseProductOptionPriceStatus> = listOf(),
    ): Token<MSRP_REVIEW_AUDIT_APPEAL> {
        val selectedPriceTokens = selectedStatuses.flatMap(::seedPriceTokens)
        val unselectedPriceTokens = unselectedStatuses.flatMap(::seedPriceTokens)
        return transactor.callPrimary { session ->
            val feedback = feedbackFactory.create(
                session = session,
                brandToken = brandToken,
                userToken = Token.generate<USER>(),
            )
            for (priceToken in selectedPriceTokens + unselectedPriceTokens) {
                feedbackIssueFactory.create(
                    session = session,
                    mispricingResolutionFeedbackToken = feedback.token,
                    productUniverseProductOptionPriceToken = priceToken,
                    isSelectedForReview = priceToken in selectedPriceTokens,
                )
            }
            msrpAppealFactory.create(
                session = session,
                brandToken = brandToken,
                mispricingResolutionFeedbackToken = feedback.token,
            ).token
        }
    }

    private fun seedPriceTokens(
        status: ProductUniverseProductOptionPriceStatus,
    ): List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>> {
        return priceTestHelper.createPricingIssueTokens(
            brandToken = brandToken,
            capturedAt = clock.currentDateTime(),
            status = status,
        )
    }

    private fun decideMsrpAppeal(
        appealToken: Token<MSRP_REVIEW_AUDIT_APPEAL>,
        decision: CatalogMsrpAppealDecision,
        decidedByUserToken: Token<USER>,
    ) {
        transactor.callPrimary { session ->
            MsrpViolationAppealQueries.findByToken(session, appealToken).setDecision(
                session = session,
                decision = decision,
                decidedByUserToken = decidedByUserToken,
                adminComment = null,
                decidedAt = clock.currentDateTime(),
            )
        }
    }

    private fun saveAudit(auditToken: Token<PRICING_VIOLATION_AUDIT>) {
        val now = clock.currentDateTime()
        val event = PricingViolationAuditEvent(
            token = auditToken,
            version = 1L,
            brandToken = brandToken,
            documentToken = null,
            catalogVerificationCheckToken = null,
            deadlineAt = null,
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
            numPricingReviewProductsIndicatingViolation = WSP_VIOLATION_COUNT.toLong(),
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

    private fun saveViolation(auditToken: Token<PRICING_VIOLATION_AUDIT>) {
        val now = clock.currentDateTime()
        val event = ProductOptionPriceViolationEvent(
            token = Token.generate<PRODUCT_OPTION_PRICE_VIOLATION>(),
            productToken = Token.generate<PRODUCT>(),
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            priceRegion = PriceRegion.USA,
            resolvedAt = null,
            firstDelistedAt = null,
            resolutionType = null,
            violationState = ViolationState.NEEDS_REVIEW,
            targetPrice = FaireMoney(amountCents = 1_000L, currency = "USD"),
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
    }

    private fun saveWspAppeal(
        auditToken: Token<PRICING_VIOLATION_AUDIT>,
        adminToken: Token<USER>,
    ): Token<PRICING_VIOLATION_AUDIT_APPEAL> {
        val now = clock.currentDateTime()
        val event = PricingViolationAuditAppealEvent(
            token = Token.generate<PRICING_VIOLATION_AUDIT_APPEAL>(),
            version = 1L,
            adminToken = adminToken,
            pricingViolationAuditToken = auditToken,
            appealType = AppealType.OTHER,
            appealOtherNote = null,
            appealDecision = AppealDecision.REJECTED,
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
        return event.token
    }

    private fun saveReplicatedEntity(save: (WriteSession) -> Unit) {
        replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("MAR-819") {
            transactor.callPrimary { session -> save(session) }
        }
    }
}
