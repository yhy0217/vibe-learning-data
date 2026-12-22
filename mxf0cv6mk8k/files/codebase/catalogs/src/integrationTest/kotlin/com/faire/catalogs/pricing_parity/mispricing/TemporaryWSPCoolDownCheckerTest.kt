package com.faire.catalogs.pricing_parity.mispricing

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.price_violation.DbCatalogProductOptionPriceViolation
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAudit
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAuditAppeal
import com.faire.catalogs.pricing_parity.mispricing.service.TemporaryWSPCoolDownChecker
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT_APPEAL
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_OPTION_PRICE_VIOLATION
import com.faire.core.event.ReplicatedEntityWriteEnforcer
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
import com.faire.proto.pricing_parity.PricingReviewState.BRAND_OUTREACH
import com.faire.proto.pricing_parity.PricingReviewState.CATALOG_REVIEW
import com.faire.proto.pricing_parity.PricingReviewState.HALT
import com.faire.proto.pricing_parity.PricingReviewState.IN_INITIAL_REVIEW
import com.faire.proto.pricing_parity.PricingReviewState.IN_SECONDARY_REVIEW
import com.faire.proto.pricing_parity.PricingReviewState.REVIEWS_COMPLETED
import com.faire.proto.pricing_parity.VerificationType
import com.faire.proto.pricing_parity.ViolationState
import com.faire.proto.pricing_parity.ViolationState.NEEDS_REVIEW
import com.faire.proto.pricing_parity.ViolationState.RESOLVED
import com.faire.proto.product.PriceRegion
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

/**
 * Covers each cool-down clause plus the silent and paused exclusions that the replaced monolith
 * gate was missing, and the day-long caching of the computed brand set.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class TemporaryWSPCoolDownCheckerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var checker: TemporaryWSPCoolDownChecker

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

    @Test
    fun `brand with no audit is not in cool down`() {
        assertThat(checker.isInCoolDown(Token.generate())).isFalse()
    }

    @Test
    fun `brand with an unpaused audit still being reviewed by ops is in cool down`() {
        val inInitialReviewBrand = Token.generate<BRAND>()
        val inSecondaryReviewBrand = Token.generate<BRAND>()
        val reviewsCompletedBrand = Token.generate<BRAND>()
        saveAudit(
            brandToken = inInitialReviewBrand,
            reviewState = IN_INITIAL_REVIEW,
            createdAt = createdOutsideCoolDownWindow(),
        )
        saveAudit(
            brandToken = inSecondaryReviewBrand,
            reviewState = IN_SECONDARY_REVIEW,
            createdAt = createdOutsideCoolDownWindow(),
        )
        saveAudit(
            brandToken = reviewsCompletedBrand,
            reviewState = REVIEWS_COMPLETED,
            createdAt = createdOutsideCoolDownWindow(),
        )

        assertThat(checker.isInCoolDown(inInitialReviewBrand)).isTrue()
        assertThat(checker.isInCoolDown(inSecondaryReviewBrand)).isTrue()
        assertThat(checker.isInCoolDown(reviewsCompletedBrand)).isTrue()
    }

    @Test
    fun `brand whose audit is paused in the review queue is not in cool down`() {
        val brandToken = Token.generate<BRAND>()
        saveAudit(
            brandToken = brandToken,
            reviewState = IN_INITIAL_REVIEW,
            isPausedInReviewQueue = true,
            createdAt = createdOutsideCoolDownWindow(),
        )

        assertThat(checker.isInCoolDown(brandToken)).isFalse()
    }

    @Test
    fun `brand whose only audit is silent is not in cool down`() {
        val brandToken = Token.generate<BRAND>()
        saveAudit(brandToken = brandToken, reviewState = IN_INITIAL_REVIEW, isSilent = true)

        assertThat(checker.isInCoolDown(brandToken)).isFalse()
    }

    @Test
    fun `brand whose only audit is cross platform is not in cool down`() {
        val brandToken = Token.generate<BRAND>()
        saveAudit(
            brandToken = brandToken,
            reviewState = IN_INITIAL_REVIEW,
            verificationType = VerificationType.CROSS_PLATFORM,
        )

        assertThat(checker.isInCoolDown(brandToken)).isFalse()
    }

    @Test
    fun `brand whose audit is halted is not in cool down`() {
        val brandToken = Token.generate<BRAND>()
        saveAudit(
            brandToken = brandToken,
            reviewState = HALT,
            createdAt = createdOutsideCoolDownWindow(),
        )

        assertThat(checker.isInCoolDown(brandToken)).isFalse()
    }

    @Test
    fun `brand with a non-silent audit created in the last 90 days is in cool down`() {
        val withinWindowBrand = Token.generate<BRAND>()
        val outsideWindowBrand = Token.generate<BRAND>()
        val catalogReviewBrand = Token.generate<BRAND>()
        saveAudit(
            brandToken = withinWindowBrand,
            reviewState = BRAND_OUTREACH,
            createdAt = clock.currentDateTime().minusDays(89),
            deadlineAt = clock.currentDateTime().minusDays(1),
            pricingVerifiedAt = clock.currentDateTime().minusDays(1),
        )
        saveAudit(
            brandToken = outsideWindowBrand,
            reviewState = BRAND_OUTREACH,
            createdAt = createdOutsideCoolDownWindow(),
            deadlineAt = clock.currentDateTime().minusDays(1),
            pricingVerifiedAt = clock.currentDateTime().minusDays(1),
        )
        saveAudit(
            brandToken = catalogReviewBrand,
            reviewState = CATALOG_REVIEW,
            createdAt = clock.currentDateTime().minusDays(20),
        )

        assertThat(checker.isInCoolDown(withinWindowBrand)).isTrue()
        assertThat(checker.isInCoolDown(outsideWindowBrand)).isFalse()
        assertThat(checker.isInCoolDown(catalogReviewBrand)).isTrue()
    }

    @Test
    fun `brand in outreach is in cool down while its deadline is open and pricing is unverified`() {
        val openDeadlineBrand = Token.generate<BRAND>()
        val passedDeadlineBrand = Token.generate<BRAND>()
        val verifiedBrand = Token.generate<BRAND>()
        saveAudit(
            brandToken = openDeadlineBrand,
            reviewState = BRAND_OUTREACH,
            createdAt = createdOutsideCoolDownWindow(),
            deadlineAt = clock.currentDateTime().plusDays(1),
        )
        saveAudit(
            brandToken = passedDeadlineBrand,
            reviewState = BRAND_OUTREACH,
            createdAt = createdOutsideCoolDownWindow(),
            deadlineAt = clock.currentDateTime().minusDays(1),
        )
        saveAudit(
            brandToken = verifiedBrand,
            reviewState = BRAND_OUTREACH,
            createdAt = createdOutsideCoolDownWindow(),
            deadlineAt = clock.currentDateTime().plusDays(1),
            pricingVerifiedAt = clock.currentDateTime().minusDays(1),
        )

        assertThat(checker.isInCoolDown(openDeadlineBrand)).isTrue()
        assertThat(checker.isInCoolDown(passedDeadlineBrand)).isFalse()
        assertThat(checker.isInCoolDown(verifiedBrand)).isFalse()
    }

    @Test
    fun `brand in outreach with an unresolved violation is in cool down`() {
        val unresolvedBrand = Token.generate<BRAND>()
        val resolvedBrand = Token.generate<BRAND>()
        saveViolation(
            auditToken = saveAudit(
                brandToken = unresolvedBrand,
                reviewState = BRAND_OUTREACH,
                createdAt = createdOutsideCoolDownWindow(),
            ),
            violationState = NEEDS_REVIEW,
        )
        saveViolation(
            auditToken = saveAudit(
                brandToken = resolvedBrand,
                reviewState = BRAND_OUTREACH,
                createdAt = createdOutsideCoolDownWindow(),
            ),
            violationState = RESOLVED,
        )

        assertThat(checker.isInCoolDown(unresolvedBrand)).isTrue()
        assertThat(checker.isInCoolDown(resolvedBrand)).isFalse()
    }

    @Test
    fun `brand with an undecided appeal is in cool down`() {
        val undecidedAppealBrand = Token.generate<BRAND>()
        val decidedAppealBrand = Token.generate<BRAND>()
        saveAppeal(
            auditToken = saveAudit(
                brandToken = undecidedAppealBrand,
                reviewState = BRAND_OUTREACH,
                createdAt = createdOutsideCoolDownWindow(),
            ),
            appealDecision = null,
        )
        saveAppeal(
            auditToken = saveAudit(
                brandToken = decidedAppealBrand,
                reviewState = BRAND_OUTREACH,
                createdAt = createdOutsideCoolDownWindow(),
            ),
            appealDecision = AppealDecision.REJECTED,
        )

        assertThat(checker.isInCoolDown(undecidedAppealBrand)).isTrue()
        assertThat(checker.isInCoolDown(decidedAppealBrand)).isFalse()
    }

    @Test
    fun `cool down membership is cached for a day and recomputed once it expires`() {
        val brandToken = Token.generate<BRAND>()
        assertThat(checker.isInCoolDown(brandToken)).isFalse()
        saveAudit(brandToken = brandToken, reviewState = IN_INITIAL_REVIEW)

        assertThat(checker.isInCoolDown(brandToken)).isFalse()

        clock.advance(2, TimeUnit.DAYS)

        assertThat(checker.isInCoolDown(brandToken)).isTrue()
    }

    private fun createdOutsideCoolDownWindow(): DateTime = clock.currentDateTime().minusDays(91)

    private fun saveAudit(
        brandToken: Token<BRAND>,
        reviewState: PricingReviewState,
        isSilent: Boolean = false,
        isPausedInReviewQueue: Boolean = false,
        verificationType: VerificationType = VerificationType.DIRECT,
        createdAt: DateTime = clock.currentDateTime(),
        deadlineAt: DateTime? = null,
        pricingVerifiedAt: DateTime? = null,
    ): Token<PRICING_VIOLATION_AUDIT> {
        val auditToken = Token.generate<PRICING_VIOLATION_AUDIT>()
        val event = PricingViolationAuditEvent(
            token = auditToken,
            version = 1L,
            brandToken = brandToken,
            documentToken = null,
            catalogVerificationCheckToken = null,
            deadlineAt = deadlineAt,
            dsPartition = createdAt,
            impressionsRank = null,
            reviewState = reviewState,
            brandOutreachSentAt = null,
            comment = "",
            thirdPartySource = null,
            verificationType = verificationType,
            hasEscalatedProducts = false,
            isPausedInReviewQueue = isPausedInReviewQueue,
            reviewSecondBatch = false,
            pricingVerifiedAt = pricingVerifiedAt,
            numPricingReviewProductsIndicatingViolation = 1L,
            isSilent = isSilent,
            createdAt = createdAt,
            updatedAt = createdAt,
        )
        saveReplicatedEntity { session ->
            val dbAudit = DbCatalogPricingViolationAudit()
            dbAudit.initialize(session, event)
            dbAudit.sync(event)
            session.save(dbAudit)
        }
        return auditToken
    }

    private fun saveViolation(
        auditToken: Token<PRICING_VIOLATION_AUDIT>,
        violationState: ViolationState,
    ) {
        val event = ProductOptionPriceViolationEvent(
            token = Token.generate<PRODUCT_OPTION_PRICE_VIOLATION>(),
            productToken = Token.generate<PRODUCT>(),
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            priceRegion = PriceRegion.USA,
            resolvedAt = null,
            firstDelistedAt = null,
            resolutionType = null,
            violationState = violationState,
            targetPrice = FaireMoney(amountCents = 1_000L, currency = "USD"),
            sourceProductLink = null,
            pricingViolationAuditToken = auditToken,
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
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
        appealDecision: AppealDecision?,
    ) {
        val event = PricingViolationAuditAppealEvent(
            token = Token.generate<PRICING_VIOLATION_AUDIT_APPEAL>(),
            version = 1L,
            adminToken = null,
            pricingViolationAuditToken = auditToken,
            appealType = AppealType.OTHER,
            appealOtherNote = null,
            appealDecision = appealDecision,
            adminNote = null,
            respondedAt = null,
            appealResolutionReason = null,
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
        )
        saveReplicatedEntity { session ->
            val dbAppeal = DbCatalogPricingViolationAuditAppeal()
            dbAppeal.initialize(session, event)
            dbAppeal.sync(event)
            session.save(dbAppeal)
        }
    }

    private fun saveReplicatedEntity(save: (WriteSession) -> Unit) {
        replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("MAR-470") {
            transactor.callPrimary { session -> save(session) }
        }
    }
}
