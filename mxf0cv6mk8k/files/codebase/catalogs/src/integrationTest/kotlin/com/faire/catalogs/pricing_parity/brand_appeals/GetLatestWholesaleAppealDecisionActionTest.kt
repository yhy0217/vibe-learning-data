package com.faire.catalogs.pricing_parity.brand_appeals

import com.faire.api.isForbidden
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.price_violation.DbCatalogProductOptionPriceViolation
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAudit
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAuditAppeal
import com.faire.catalogs.pricing_parity.brand_appeals.endpoint.GetLatestWholesaleAppealDecisionAction
import com.faire.catalogs.pricing_parity.brand_appeals.service.AppealExpectedDecisionDateResolver
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AnonymousUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT_APPEAL
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION_PRICE_VIOLATION
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.ReplicatedEntityWriteEnforcer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.ProductBuilder
import com.faire.products.PricingViolationAuditAppealEvent
import com.faire.products.PricingViolationAuditEvent
import com.faire.products.ProductOptionPriceViolationEvent
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.pricing_parity.AppealDecision
import com.faire.proto.pricing_parity.AppealType
import com.faire.proto.pricing_parity.PricingReviewState
import com.faire.proto.pricing_parity.ResolutionType
import com.faire.proto.pricing_parity.VerificationType
import com.faire.proto.pricing_parity.ViolationState
import com.faire.proto.pricing_parity.brand_appeals.BrandAppealDecision
import com.faire.proto.pricing_parity.brand_appeals.BrandAppealDecision.AppealSystem
import com.faire.proto.pricing_parity.brand_appeals.BrandAppealDecision.Status
import com.faire.proto.pricing_parity.brand_appeals.BrandAppealDecision.VisibilityRestoration
import com.faire.proto.product.PriceRegion
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val REPLICATED_WRITE_REASON = "MAR-819"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class GetLatestWholesaleAppealDecisionActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `returns no appeal when the brand has never appealed`() {
        saveAudit(brand.token)

        assertThat(getLatestAppeal()).isNull()
    }

    @Test
    fun `reports an undecided appeal as in review, counting distinct products under review`() {
        val auditToken = saveAudit(brand.token)
        val twoOptionProduct = Token.generate<PRODUCT>()
        saveViolation(auditToken, ViolationState.IN_REVIEW, productToken = twoOptionProduct)
        saveViolation(auditToken, ViolationState.IN_REVIEW, productToken = twoOptionProduct)
        saveViolation(auditToken, ViolationState.IN_REVIEW)
        saveAppeal(auditToken, decision = null)
        val submittedAt = clock.currentDateTime()

        val appeal = getLatestAppeal()!!

        with(appeal) {
            assertThat(system).isEqualTo(AppealSystem.WHOLESALE)
            assertThat(status).isEqualTo(Status.IN_REVIEW)
            assertThat(this.submittedAt).isEqualTo(submittedAt.millis)
            assertThat(decidedAt).isNull()
            assertThat(expectedDecisionAt)
                .isEqualTo(AppealExpectedDecisionDateResolver.expectedDecisionAt(submittedAt).millis)
            assertThat(productCount).isEqualTo(2L)
            assertThat(visibilityRestoration).isEqualTo(VisibilityRestoration.NOT_APPLICABLE)
        }
    }

    @Test
    fun `reports restored visibility when an approval resolved a delisted product`() {
        val auditToken = saveAudit(brand.token)
        saveViolation(
            auditToken = auditToken,
            violationState = ViolationState.RESOLVED,
            resolutionType = ResolutionType.APPEALED,
            firstDelistedAt = clock.currentDateTime().minusDays(1),
        )
        saveAppeal(auditToken, decision = AppealDecision.APPROVED)

        val appeal = getLatestAppeal()!!

        with(appeal) {
            assertThat(status).isEqualTo(Status.APPROVED)
            assertThat(decidedAt).isEqualTo(clock.currentTimeMillis())
            assertThat(productCount).isEqualTo(1L)
            assertThat(visibilityRestoration).isEqualTo(VisibilityRestoration.RESTORED)
        }
    }

    @Test
    fun `does not report restored visibility when the product is still delisted on an older audit`() {
        val appeal = approveAppealWithOtherAuditViolation(Token.generate(), ViolationState.DELISTED)

        assertThat(appeal.visibilityRestoration).isEqualTo(VisibilityRestoration.NOT_APPLICABLE)
    }

    @Test
    fun `reports restored visibility when the only other delisted violation is on a soft-deleted product`() {
        val product = buildProduct()
        brandUser.deleteProduct(product.token!!)

        val appeal = approveAppealWithOtherAuditViolation(product.token!!.toToken(), ViolationState.DELISTED)

        assertThat(appeal.visibilityRestoration).isEqualTo(VisibilityRestoration.RESTORED)
    }

    @Test
    fun `reports restored visibility when a for-sale product is in review on another audit`() {
        val product = buildProduct()

        val appeal = approveAppealWithOtherAuditViolation(product.token!!.toToken(), ViolationState.IN_REVIEW)

        assertThat(appeal.visibilityRestoration).isEqualTo(VisibilityRestoration.RESTORED)
    }

    @Test
    fun `does not report restored visibility when a not-for-sale product is in review on another audit`() {
        val product = buildProduct()
        brandUser.updateProduct(
            product.toBrandProductUpdate().copy(lifecycleState = Product.LifecycleState.UNPUBLISHED),
        )

        val appeal = approveAppealWithOtherAuditViolation(product.token!!.toToken(), ViolationState.IN_REVIEW)

        assertThat(appeal.visibilityRestoration).isEqualTo(VisibilityRestoration.NOT_APPLICABLE)
    }

    @Test
    fun `reports a rejected appeal without restored visibility`() {
        val auditToken = saveAudit(brand.token)
        saveViolation(
            auditToken = auditToken,
            violationState = ViolationState.DELISTED,
            firstDelistedAt = clock.currentDateTime().minusDays(1),
        )
        saveAppeal(auditToken, decision = AppealDecision.REJECTED)

        val appeal = getLatestAppeal()!!

        with(appeal) {
            assertThat(status).isEqualTo(Status.REJECTED)
            assertThat(productCount).isEqualTo(1L)
            assertThat(visibilityRestoration).isEqualTo(VisibilityRestoration.NOT_APPLICABLE)
        }
    }

    @Test
    fun `returns the most recently submitted appeal across the brand's audits`() {
        saveAppeal(saveAudit(brand.token), decision = AppealDecision.REJECTED)
        clock.advance(TimeUnit.DAYS.toMillis(1))
        saveAppeal(saveAudit(brand.token), decision = null)

        val appeal = getLatestAppeal()!!

        assertThat(appeal.status).isEqualTo(Status.IN_REVIEW)
        assertThat(appeal.submittedAt).isEqualTo(clock.currentTimeMillis())
    }

    @Test
    fun `reads the audit appeals of one submission as a single appeal, even across a second boundary`() {
        val approvedAuditToken = saveAudit(brand.token)
        saveViolation(approvedAuditToken, ViolationState.RESOLVED, resolutionType = ResolutionType.APPEALED)
        saveAppeal(approvedAuditToken, decision = AppealDecision.APPROVED)
        val inReviewAuditToken = saveAudit(brand.token)
        saveViolation(inReviewAuditToken, ViolationState.IN_REVIEW)
        saveViolation(inReviewAuditToken, ViolationState.IN_REVIEW)
        clock.advance(TimeUnit.SECONDS.toMillis(1))
        saveAppeal(inReviewAuditToken, decision = null)

        val appeal = getLatestAppeal()!!

        with(appeal) {
            assertThat(status).isEqualTo(Status.IN_REVIEW)
            assertThat(decidedAt).isNull()
            assertThat(productCount).isEqualTo(3L)
        }
    }

    @Test
    fun `does not return another brand's appeal`() {
        val otherBrandToken = brandBuilderProvider.get().build().token
        saveAppeal(saveAudit(otherBrandToken), decision = null)

        assertThat(getLatestAppeal()).isNull()
    }

    @Test
    fun `rejects a caller without a brand session`() {
        val anonymousUser = anonymousUserTesterFactory.create()

        assertThatThrownBy {
            anonymousUser.action<GetLatestWholesaleAppealDecisionAction>().getLatestWholesaleAppealDecision()
        }.isForbidden()
    }

    private fun buildProduct(): Product = productBuilderProvider.get().build(brand)

    private fun approveAppealWithOtherAuditViolation(
        productToken: Token<PRODUCT>,
        otherViolationState: ViolationState,
    ): BrandAppealDecision {
        val delistedAt = clock.currentDateTime().minusDays(1)
        val olderAuditToken = saveAudit(brand.token)
        saveViolation(olderAuditToken, otherViolationState, firstDelistedAt = delistedAt, productToken = productToken)
        clock.advance(TimeUnit.HOURS.toMillis(1))
        val auditToken = saveAudit(brand.token)
        saveViolation(
            auditToken = auditToken,
            violationState = ViolationState.RESOLVED,
            resolutionType = ResolutionType.APPEALED,
            firstDelistedAt = delistedAt,
            productToken = productToken,
        )
        saveAppeal(auditToken, decision = AppealDecision.APPROVED)

        val appeal = getLatestAppeal()!!
        assertThat(appeal.status).isEqualTo(Status.APPROVED)
        return appeal
    }

    private fun getLatestAppeal(): BrandAppealDecision? =
        brandUser.action<GetLatestWholesaleAppealDecisionAction>().getLatestWholesaleAppealDecision().appeal

    private fun saveAudit(brandToken: Token<BRAND>): Token<PRICING_VIOLATION_AUDIT> {
        val now = clock.currentDateTime()
        val event = PricingViolationAuditEvent(
            token = Token.generate<PRICING_VIOLATION_AUDIT>(),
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
            verificationType = VerificationType.DIRECT,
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
        return event.token
    }

    private fun saveViolation(
        auditToken: Token<PRICING_VIOLATION_AUDIT>,
        violationState: ViolationState,
        resolutionType: ResolutionType? = null,
        firstDelistedAt: DateTime? = null,
        productToken: Token<PRODUCT> = Token.generate(),
    ) {
        val now = clock.currentDateTime()
        val event = ProductOptionPriceViolationEvent(
            token = Token.generate<PRODUCT_OPTION_PRICE_VIOLATION>(),
            productToken = productToken,
            productOptionToken = Token.generate(),
            priceRegion = PriceRegion.USA,
            resolvedAt = now.takeIf { violationState == ViolationState.RESOLVED },
            firstDelistedAt = firstDelistedAt,
            resolutionType = resolutionType,
            violationState = violationState,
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

    private fun saveAppeal(
        auditToken: Token<PRICING_VIOLATION_AUDIT>,
        decision: AppealDecision?,
    ) {
        val now = clock.currentDateTime()
        val event = PricingViolationAuditAppealEvent(
            token = Token.generate<PRICING_VIOLATION_AUDIT_APPEAL>(),
            version = 1L,
            adminToken = decision?.let { Token.generate<USER>() },
            pricingViolationAuditToken = auditToken,
            appealType = AppealType.OTHER,
            appealOtherNote = null,
            appealDecision = decision,
            adminNote = null,
            respondedAt = now.takeIf { decision != null },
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
    }

    private fun saveReplicatedEntity(save: (WriteSession) -> Unit) {
        replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites(REPLICATED_WRITE_REASON) {
            transactor.callPrimary { session -> save(session) }
        }
    }
}
