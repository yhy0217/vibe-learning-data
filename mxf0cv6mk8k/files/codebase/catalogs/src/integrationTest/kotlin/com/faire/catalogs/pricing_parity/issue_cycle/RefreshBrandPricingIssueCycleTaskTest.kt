package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAudit
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.OVERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.BRAND_WEBSITE
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.pricing_parity.issue_cycle.jobs.RefreshBrandPricingIssueCycleJob
import com.faire.catalogs.pricing_parity.issue_cycle.task.RefreshBrandPricingIssueCycleTask
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ReplicatedEntityWriteEnforcer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.products.PricingViolationAuditEvent
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.PricingReviewState
import com.faire.proto.pricing_parity.VerificationType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class RefreshBrandPricingIssueCycleTaskTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var task: RefreshBrandPricingIssueCycleTask

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

    @Test
    fun `enqueues refresh jobs for brands with pricing issues updated in the last 25 hours`() {
        val staleBrandToken = Token.generate<BRAND>()
        val recentBrandToken = Token.generate<BRAND>()
        createIssue(brandToken = staleBrandToken)
        clock.advance(26, TimeUnit.HOURS)
        createIssue(brandToken = recentBrandToken)

        task.doWork()

        assertThat(jobPublisher.publishedJobs<RefreshBrandPricingIssueCycleJob>())
            .containsExactly(RefreshBrandPricingIssueCycleJob(brandToken = recentBrandToken))
    }

    @Test
    fun `enqueues refresh jobs for brands with wholesale price audits updated in the last 25 hours`() {
        val staleBrandToken = Token.generate<BRAND>()
        val recentBrandToken = Token.generate<BRAND>()
        createWholesalePriceAudit(brandToken = staleBrandToken)
        clock.advance(26, TimeUnit.HOURS)
        createWholesalePriceAudit(brandToken = recentBrandToken)

        task.doWork()

        assertThat(jobPublisher.publishedJobs<RefreshBrandPricingIssueCycleJob>())
            .containsExactly(RefreshBrandPricingIssueCycleJob(brandToken = recentBrandToken))
    }

    @Test
    fun `enqueues one job when a brand has both recent msrp and wsp updates`() {
        val brandToken = Token.generate<BRAND>()
        createIssue(brandToken = brandToken)
        createWholesalePriceAudit(brandToken = brandToken)

        task.doWork()

        assertThat(jobPublisher.publishedJobs<RefreshBrandPricingIssueCycleJob>())
            .containsExactly(RefreshBrandPricingIssueCycleJob(brandToken = brandToken))
    }

    private fun createIssue(brandToken: Token<BRAND>) {
        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = Token.generate<PRODUCT_OPTION>(),
                productToken = Token.generate<PRODUCT>(),
                brandToken = brandToken,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = BRAND_WEBSITE,
                issueType = OVERPRICED,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = PENDING,
            )
        }
    }

    private fun createWholesalePriceAudit(brandToken: Token<BRAND>) {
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
        replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("MAR-293") {
            transactor.callPrimary { session ->
                val dbAudit = DbCatalogPricingViolationAudit()
                dbAudit.initialize(session, event)
                dbAudit.sync(event)
                session.save(dbAudit)
            }
        }
    }
}
