package com.faire.catalogs.pricing_parity.brand_admin

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalog_verification.client.FakeInternalCatalogVerificationCheckServiceApi
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.BrandPricingIssueCycleTestHelper
import com.faire.catalogs.persistence.pricing_parity.MsrpReviewAuditTestHelper
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOption
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAudit
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.brand_admin.endpoint.GetBrandPricingIssueCycleAction
import com.faire.catalogs.pricing_parity.brand_admin.endpoint.GetPricingParityBrandSummaryAction
import com.faire.catalogs.pricing_parity.brand_admin.endpoint.ListBrandPricingIssueCyclesAction
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.CATALOG_VERIFICATION_CHECK
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRODUCT_OPTION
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
import com.faire.products.PricingViolationAuditEvent
import com.faire.proto.catalog_verification.CatalogVerificationCheckReviewStatus
import com.faire.proto.catalog_verification.GetInternalCatalogVerificationCheckResponse
import com.faire.proto.catalog_verification.InternalCatalogVerificationCheckItem
import com.faire.proto.catalog_verification.NoCatalogReason
import com.faire.proto.catalog_verification.NoCatalogReasonIssue
import com.faire.proto.catalog_verification.NoCatalogValidationReason
import com.faire.proto.catalog_verification_common.CatalogVerificationCheckItemIssue
import com.faire.proto.pricing_parity.PricingReviewState
import com.faire.proto.pricing_parity.VerificationType
import com.faire.proto.pricing_parity.admin.CatalogCheck
import com.faire.proto.pricing_parity.admin.CatalogCheckItem
import com.faire.proto.pricing_parity.admin.GetBrandPricingIssueCycleResponse
import com.faire.proto.pricing_parity.admin.GetPricingParityBrandSummaryResponse
import com.faire.proto.pricing_parity.admin.ListBrandPricingIssueCyclesResponse
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.IOException

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPricingIssueCycleSourceActionTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestCatalogsAppModule)
            install(FaireAuthModule())
        }
    }

    @Inject private lateinit var adminUserTesterFactory: AdminUserTester.Factory
    @Inject private lateinit var serviceEventFixture: ServiceEventFixture
    @Inject private lateinit var clock: TestClock
    @Inject private lateinit var transactor: Transactor
    @Inject private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer
    @Inject private lateinit var cycleTestHelper: BrandPricingIssueCycleTestHelper
    @Inject private lateinit var msrpReviewAuditTestHelper: MsrpReviewAuditTestHelper
    @Inject private lateinit var priceTestHelper: ProductUniverseProductOptionPriceTestHelper
    @Inject private lateinit var reviewItemFactory: DbMsrpReviewItem.Factory
    @Inject private lateinit var reviewItemProductOptionFactory: DbMsrpReviewItemProductOption.Factory
    @Inject private lateinit var internalCatalogVerificationCheckServiceApi: FakeInternalCatalogVerificationCheckServiceApi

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
    fun `resolves MSRP review audit from cycle issue lineage even when review finishes before outreach windowStart`() {
        val capturedAt = now.minusDays(12)
        val readyForBrandAt = now.minusDays(11)
        val windowStart = now.minusDays(10)
        val auditToken = createReadyAudit(brand.token, readyForBrandAt)
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val priceToken = priceTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            capturedAt = capturedAt,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            productOptionTokens = listOf(optionToken),
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            isEgregious = true,
            readyForActionsAt = windowStart,
        ).single()
        linkPriceToAudit(auditToken, optionToken, priceToken)
        val msrpCycleToken = cycleTestHelper.createCycle(
            brandToken = brand.token,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = windowStart,
            firstCaptureAt = capturedAt,
            lastCaptureAt = capturedAt,
            actionDeadlineAt = now.plusDays(10),
        )
        with(admin.getCycle(msrpCycleToken).cycle!!.source!!) {
            assertThat(msrpReviewAuditToken).isEqualTo(auditToken.id)
            assertThat(msrpReviewCompletedAt).isEqualTo(readyForBrandAt.millis)
            assertThat(catalogCheck).isNull()
        }

        val noMatchBrand = serviceEventFixture.createBrand()
        val unreadyAuditToken = msrpReviewAuditTestHelper.createAudit(
            brandToken = noMatchBrand.token,
            state = MsrpReviewAuditState.REVIEWS_COMPLETED,
            reviewsCompletedAt = now.minusDays(5),
        )
        val noMatchOptionToken = Token.generate<PRODUCT_OPTION>()
        val noMatchPriceToken = priceTestHelper.createPricingIssueTokens(
            brandToken = noMatchBrand.token,
            capturedAt = capturedAt,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            productOptionTokens = listOf(noMatchOptionToken),
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            isEgregious = true,
            readyForActionsAt = windowStart,
        ).single()
        linkPriceToAudit(unreadyAuditToken, noMatchOptionToken, noMatchPriceToken)
        val noMatchCycle = cycleTestHelper.createCycle(
            brandToken = noMatchBrand.token,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = windowStart,
            firstCaptureAt = capturedAt,
            lastCaptureAt = capturedAt,
            actionDeadlineAt = now.minusDays(2),
        )
        with(admin.getCycle(noMatchCycle, noMatchBrand.token).cycle!!.source!!) {
            assertThat(msrpReviewAuditToken).isNull()
            assertThat(msrpReviewCompletedAt).isNull()
        }
    }

    @Test
    fun `isolates Amazon and non-Amazon MSRP audits on the same brand and omits remediation cycles`() {
        val capturedAt = now.minusDays(12)
        val readyForBrandAt = now.minusDays(11)
        val windowStart = now.minusDays(10)
        val amazonAuditToken = createReadyAudit(brand.token, readyForBrandAt)
        val amazonOptionToken = Token.generate<PRODUCT_OPTION>()
        val amazonPriceToken = priceTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            capturedAt = capturedAt,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            productOptionTokens = listOf(amazonOptionToken),
            source = ProductUniverseProductOptionPriceSource.AMAZON,
            isEgregious = true,
            readyForActionsAt = windowStart,
        ).single()
        linkPriceToAudit(amazonAuditToken, amazonOptionToken, amazonPriceToken)
        val amazonCycleWindowEnd = now.minusDays(5)
        val postCloseAmazonAuditToken = createReadyAudit(brand.token, amazonCycleWindowEnd.plusHours(1))
        val postCloseAmazonOptionToken = Token.generate<PRODUCT_OPTION>()
        val postCloseAmazonPriceToken = priceTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            capturedAt = capturedAt,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            productOptionTokens = listOf(postCloseAmazonOptionToken),
            source = ProductUniverseProductOptionPriceSource.AMAZON,
            isEgregious = true,
            readyForActionsAt = amazonCycleWindowEnd.plusHours(2),
        ).single()
        linkPriceToAudit(postCloseAmazonAuditToken, postCloseAmazonOptionToken, postCloseAmazonPriceToken)
        val amazonCycleToken = cycleTestHelper.createCycle(
            brandToken = brand.token,
            program = PricingProgram.AMAZON_ENFORCEMENT,
            windowStart = windowStart,
            windowEnd = amazonCycleWindowEnd,
            firstCaptureAt = capturedAt,
            lastCaptureAt = capturedAt,
            actionDeadlineAt = now.plusDays(10),
        )

        priceTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            capturedAt = capturedAt,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            isEgregious = true,
            readyForActionsAt = windowStart,
        )
        val unreviewedMsrpCycleToken = cycleTestHelper.createCycle(
            brandToken = brand.token,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = windowStart,
            firstCaptureAt = capturedAt,
            lastCaptureAt = capturedAt,
            actionDeadlineAt = now.plusDays(10),
        )

        val remediationBrand = serviceEventFixture.createBrand()
        val remediationAuditToken = createReadyAudit(remediationBrand.token, readyForBrandAt)
        val remediationOptionToken = Token.generate<PRODUCT_OPTION>()
        val remediationPriceToken = priceTestHelper.createPricingIssueTokens(
            brandToken = remediationBrand.token,
            capturedAt = capturedAt,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            productOptionTokens = listOf(remediationOptionToken),
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            isEgregious = false,
            readyForActionsAt = windowStart,
        ).single()
        linkPriceToAudit(remediationAuditToken, remediationOptionToken, remediationPriceToken)
        val remediationCycleToken = cycleTestHelper.createCycle(
            brandToken = remediationBrand.token,
            program = PricingProgram.OVERPRICE_REMEDIATION,
            windowStart = windowStart,
            firstCaptureAt = capturedAt,
            lastCaptureAt = capturedAt,
        )

        with(admin.getCycle(amazonCycleToken).cycle!!.source!!) {
            assertThat(msrpReviewAuditToken).isEqualTo(amazonAuditToken.id)
            assertThat(msrpReviewCompletedAt).isEqualTo(readyForBrandAt.millis)
        }
        with(admin.getCycle(unreviewedMsrpCycleToken).cycle!!.source!!) {
            assertThat(msrpReviewAuditToken).isNull()
            assertThat(msrpReviewCompletedAt).isNull()
        }
        with(admin.getCycle(remediationCycleToken, remediationBrand.token).cycle!!.source!!) {
            assertThat(msrpReviewAuditToken).isNull()
            assertThat(msrpReviewCompletedAt).isNull()
        }
    }

    @Test
    fun `returns direct WSP source and catalogCheck for requested and submitted states`() {
        val deadline = now.plusDays(7)
        val requestedCycle = createWspCycle(
            verificationType = VerificationType.DIRECT,
            brandOutreachSentAt = now.minusDays(2),
            checkResponse = GetInternalCatalogVerificationCheckResponse(
                status = CatalogVerificationCheckReviewStatus.PENDING_SUBMISSION,
                deadlineAt = deadline.millis,
            ),
        )

        val requestedSource = admin.getCycle(requestedCycle.cycleToken, requestedCycle.brandToken).cycle!!.source!!
        assertThat(requestedSource.wspVerificationType).isEqualTo(VerificationType.DIRECT)
        assertThat(requestedSource.wspIsSilent).isFalse()
        assertThat(requestedSource.wspBrandOutreachSentAt).isEqualTo(now.minusDays(2).millis)
        assertThat(requestedSource.wspPricingVerifiedAt).isNull()
        assertThat(requestedSource.catalogCheck).isEqualTo(
            CatalogCheck(status = CatalogVerificationCheckReviewStatus.PENDING_SUBMISSION, deadlineAt = deadline.millis),
        )

        val submittedAt = now.minusHours(6)
        val submittedCycle = createWspCycle(
            brandToken = serviceEventFixture.createBrand().token,
            verificationType = VerificationType.DIRECT,
            brandOutreachSentAt = now.minusDays(2),
            pricingVerifiedAt = now.minusHours(1),
            checkResponse = GetInternalCatalogVerificationCheckResponse(
                status = CatalogVerificationCheckReviewStatus.PENDING_REVIEW,
                submittedAt = submittedAt.millis,
                deadlineAt = deadline.millis,
                items = listOf(
                    InternalCatalogVerificationCheckItem(
                        label = "https://brand.example.com/wholesale",
                        type = InternalCatalogVerificationCheckItem.Type.SITE,
                    ),
                ),
            ),
        )

        val submittedSource = admin.getCycle(submittedCycle.cycleToken, submittedCycle.brandToken).cycle!!.source!!
        assertThat(submittedSource.wspPricingVerifiedAt).isEqualTo(now.minusHours(1).millis)
        assertThat(submittedSource.catalogCheck).isEqualTo(
            CatalogCheck(
                status = CatalogVerificationCheckReviewStatus.PENDING_REVIEW,
                submittedAt = submittedAt.millis,
                deadlineAt = deadline.millis,
                items = listOf(CatalogCheckItem(label = "https://brand.example.com/wholesale", type = CatalogCheckItem.Type.SITE)),
            ),
        )
    }

    @Test
    fun `returns rejected catalogCheck item issues and admin comments with no password or login fields`() {
        val submittedAt = now.minusDays(2)
        val decisionMadeAt = now.minusDays(1)
        val deadlineAt = now.plusDays(5)
        val cycle = createWspCycle(
            verificationType = VerificationType.DIRECT,
            checkResponse = GetInternalCatalogVerificationCheckResponse(
                status = CatalogVerificationCheckReviewStatus.REVIEW_FAILED,
                submittedAt = submittedAt.millis,
                decisionMadeAt = decisionMadeAt.millis,
                deadlineAt = deadlineAt.millis,
                items = listOf(
                    InternalCatalogVerificationCheckItem(
                        label = "https://brand.example.com/b2b",
                        type = InternalCatalogVerificationCheckItem.Type.SITE,
                        issue = CatalogVerificationCheckItemIssue.INVALID_LOGIN_CREDENTIALS,
                        adminComment = "Portal rejected credentials",
                    ),
                    InternalCatalogVerificationCheckItem(
                        label = "wholesale-2026.pdf",
                        type = InternalCatalogVerificationCheckItem.Type.DOCUMENT,
                        issue = CatalogVerificationCheckItemIssue.INCOMPLETE_INFORMATION,
                        adminComment = "Missing SKU pricing",
                    ),
                ),
            ),
        )

        val catalogCheck = admin.getCycle(cycle.cycleToken).cycle!!.source!!.catalogCheck!!
        assertThat(catalogCheck).isEqualTo(
            CatalogCheck(
                status = CatalogVerificationCheckReviewStatus.REVIEW_FAILED,
                submittedAt = submittedAt.millis,
                decisionMadeAt = decisionMadeAt.millis,
                deadlineAt = deadlineAt.millis,
                items = listOf(
                    CatalogCheckItem(
                        label = "https://brand.example.com/b2b",
                        type = CatalogCheckItem.Type.SITE,
                        issue = CatalogVerificationCheckItemIssue.INVALID_LOGIN_CREDENTIALS,
                        adminComment = "Portal rejected credentials",
                    ),
                    CatalogCheckItem(
                        label = "wholesale-2026.pdf",
                        type = CatalogCheckItem.Type.DOCUMENT,
                        issue = CatalogVerificationCheckItemIssue.INCOMPLETE_INFORMATION,
                        adminComment = "Missing SKU pricing",
                    ),
                ),
            ),
        )
        val fieldNames = (CatalogCheck::class.java.declaredFields + CatalogCheckItem::class.java.declaredFields)
            .map { it.name.lowercase() }
        assertThat(fieldNames).noneMatch { it.contains("password") || it.contains("username") || it.contains("login") }
    }

    @Test
    fun `returns no-catalog accepted catalogCheck on a halted closed WSP cycle`() {
        val decisionMadeAt = now.minusDays(1)
        val cycle = createWspCycle(
            verificationType = VerificationType.DIRECT,
            reviewState = PricingReviewState.HALT,
            windowEnd = decisionMadeAt,
            closeReason = BrandPricingIssueCycleCloseReason.NO_VIOLATIONS,
            checkResponse = GetInternalCatalogVerificationCheckResponse(
                status = CatalogVerificationCheckReviewStatus.REVIEW_APPROVED,
                submittedAt = now.minusDays(2).millis,
                decisionMadeAt = decisionMadeAt.millis,
                noCatalogReason = NoCatalogReason.ONLY_SELL_ON_FAIRE,
                noCatalogReasonIssue = NoCatalogReasonIssue.WHOLESALE_SITE_FOUND,
                noCatalogValidationReason = NoCatalogValidationReason.ONLY_ON_FAIRE_CONFIDENCE_HIGH,
            ),
        )

        val catalogCheck = admin.getCycle(cycle.cycleToken).cycle!!.source!!.catalogCheck!!
        assertThat(catalogCheck.status).isEqualTo(CatalogVerificationCheckReviewStatus.REVIEW_APPROVED)
        assertThat(catalogCheck.noCatalogReason).isEqualTo(NoCatalogReason.ONLY_SELL_ON_FAIRE)
        assertThat(catalogCheck.noCatalogReasonIssue).isEqualTo(NoCatalogReasonIssue.WHOLESALE_SITE_FOUND)
        assertThat(catalogCheck.noCatalogValidationReason)
            .isEqualTo(NoCatalogValidationReason.ONLY_ON_FAIRE_CONFIDENCE_HIGH)
    }

    @Test
    fun `omits catalogCheck and skips RPC for cross-platform, silent, list, and summary requests`() {
        val crossPlatformCycle = createWspCycle(
            verificationType = VerificationType.CROSS_PLATFORM,
            reviewState = PricingReviewState.BRAND_OUTREACH,
            windowEnd = now.minusDays(5),
        )
        val silentCycle = createWspCycle(verificationType = VerificationType.DIRECT, isSilent = true, windowEnd = now.minusDays(4))
        createWspCycle(
            verificationType = VerificationType.DIRECT,
            checkResponse = GetInternalCatalogVerificationCheckResponse(status = CatalogVerificationCheckReviewStatus.PENDING_REVIEW),
        )

        val crossPlatformSource = admin.getCycle(crossPlatformCycle.cycleToken).cycle!!.source!!
        val silentSource = admin.getCycle(silentCycle.cycleToken).cycle!!.source!!
        val listResponse = admin.listCycles()
        val summaryResponse = admin.getSummary()

        assertThat(crossPlatformSource.wspVerificationType).isEqualTo(VerificationType.CROSS_PLATFORM)
        assertThat(crossPlatformSource.catalogCheck).isNull()
        assertThat(silentSource.wspIsSilent).isTrue()
        assertThat(silentSource.catalogCheck).isNull()
        assertThat(listResponse.cycles).allSatisfy { assertThat(it.source!!.catalogCheck).isNull() }
        assertThat(summaryResponse.openCycle!!.source!!.wspVerificationType).isEqualTo(VerificationType.DIRECT)
        assertThat(summaryResponse.openCycle!!.source!!.catalogCheck).isNull()
        assertThat(internalCatalogVerificationCheckServiceApi.invocations).isEmpty()
    }

    @Test
    fun `returns the cycle without catalogCheck when the monolith RPC fails`() {
        val cycle = createWspCycle(verificationType = VerificationType.DIRECT)
        internalCatalogVerificationCheckServiceApi.setFailure(cycle.checkToken.id) { IOException("unavailable") }

        val response = admin.getCycle(cycle.cycleToken)

        assertThat(response.cycle!!.token).isEqualTo(cycle.cycleToken.id)
        assertThat(response.cycle!!.source!!.wspVerificationType).isEqualTo(VerificationType.DIRECT)
        assertThat(response.cycle!!.source!!.catalogCheck).isNull()
        assertThat(internalCatalogVerificationCheckServiceApi.invocations).containsExactly(cycle.checkToken.id)
    }

    private fun createWspCycle(
        brandToken: Token<BRAND> = brand.token,
        verificationType: VerificationType,
        isSilent: Boolean = false,
        reviewState: PricingReviewState = PricingReviewState.CATALOG_REVIEW,
        brandOutreachSentAt: DateTime? = null,
        pricingVerifiedAt: DateTime? = null,
        windowEnd: DateTime? = null,
        closeReason: BrandPricingIssueCycleCloseReason? = null,
        checkResponse: GetInternalCatalogVerificationCheckResponse? = null,
    ): SeededWspCycle {
        val checkToken = Token.generate<CATALOG_VERIFICATION_CHECK>()
        if (checkResponse != null) {
            internalCatalogVerificationCheckServiceApi.setCheck(checkToken.id, checkResponse)
        }
        val auditToken = Token.generate<PRICING_VIOLATION_AUDIT>()
        val event = PricingViolationAuditEvent(
            token = auditToken,
            version = 1L,
            brandToken = brandToken,
            documentToken = null,
            catalogVerificationCheckToken = checkToken,
            deadlineAt = now.plusDays(7),
            dsPartition = now,
            impressionsRank = null,
            reviewState = reviewState,
            brandOutreachSentAt = brandOutreachSentAt,
            comment = "",
            thirdPartySource = null,
            verificationType = verificationType,
            hasEscalatedProducts = false,
            isPausedInReviewQueue = false,
            reviewSecondBatch = false,
            pricingVerifiedAt = pricingVerifiedAt,
            numPricingReviewProductsIndicatingViolation = 0L,
            isSilent = isSilent,
            createdAt = now,
            updatedAt = now,
        )
        saveReplicatedEntity { session ->
            val dbAudit = DbCatalogPricingViolationAudit()
            dbAudit.initialize(session, event)
            dbAudit.sync(event)
            session.save(dbAudit)
        }
        val cycleToken = cycleTestHelper.createCycle(
            brandToken = brandToken,
            program = PricingProgram.WSP_ENFORCEMENT,
            windowStart = now.minusDays(5),
            windowEnd = windowEnd,
            closeReason = closeReason,
            sourceAuditToken = auditToken,
        )
        return SeededWspCycle(brandToken = brandToken, cycleToken = cycleToken, checkToken = checkToken)
    }

    private fun createReadyAudit(brandToken: Token<BRAND>, readyForBrandAt: DateTime): Token<MSRP_REVIEW_AUDIT> =
        msrpReviewAuditTestHelper.createAudit(
            brandToken = brandToken,
            state = MsrpReviewAuditState.READY_FOR_BRAND,
            readyForBrandAt = readyForBrandAt,
        )

    private fun linkPriceToAudit(
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        productUniversePriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    ) {
        transactor.callPrimary { session ->
            val reviewItem = reviewItemFactory.create(session = session, auditToken = auditToken)
            reviewItemProductOptionFactory.create(
                session = session,
                reviewItemToken = reviewItem.token,
                productOptionToken = productOptionToken,
                productUniversePriceToken = productUniversePriceToken,
            )
        }
    }

    private fun saveReplicatedEntity(save: (WriteSession) -> Unit) {
        replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("MAR-819") {
            transactor.callPrimary { session -> save(session) }
        }
    }

    private fun AdminUserTester.getCycle(
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        brandToken: Token<BRAND> = brand.token,
    ): GetBrandPricingIssueCycleResponse =
        action<GetBrandPricingIssueCycleAction>().getBrandPricingIssueCycle(brandToken, cycleToken)

    private fun AdminUserTester.listCycles(): ListBrandPricingIssueCyclesResponse =
        action<ListBrandPricingIssueCyclesAction>().listBrandPricingIssueCycles(brand.token, null, 1, 20)

    private fun AdminUserTester.getSummary(): GetPricingParityBrandSummaryResponse =
        action<GetPricingParityBrandSummaryAction>().getPricingParityBrandSummary(brand.token)

    private data class SeededWspCycle(
        val brandToken: Token<BRAND>,
        val cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        val checkToken: Token<CATALOG_VERIFICATION_CHECK>,
    )
}
