package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.MsrpReviewAuditTestHelper
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOption
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemTable
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewInitialReviewBypassStatus
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpAuditAdvancementJob
import com.faire.catalogs.settings.MsrpReviewSettings
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.toCurrencyUnit
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.msrp_review.MsrpAuditReviewBypassConfig
import com.faire.proto.pricing_parity.msrp_review.MsrpInitialReviewFixedBypassPolicy
import com.faire.proto.pricing_parity.msrp_review.MsrpQaReviewFixedBypassPolicy
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpAuditAdvancementJobHandlerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var handler: MsrpAuditAdvancementJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var auditFactory: DbMsrpReviewAudit.Factory

    @Inject
    private lateinit var auditTestHelper: MsrpReviewAuditTestHelper

    @Inject
    private lateinit var reviewItemFactory: DbMsrpReviewItem.Factory

    @Inject
    private lateinit var reviewItemProductOptionFactory: DbMsrpReviewItemProductOption.Factory

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    private val baseTime: DateTime = DateTime.parse("2026-06-01T12:00:00Z")
    private lateinit var brand: Token<BRAND>

    @BeforeEach
    fun setUp() {
        clock.setNow(baseTime)
        brand = Token.generate()
    }

    @Test
    fun `initial review incomplete - audit stays IN_INITIAL_REVIEW`() {
        val auditToken = transactor.callPrimary { session ->
            val audit = auditFactory.create(session, brand)
            createReviewItem(session, audit.token, initialReviewRequired = true, initialReviewDone = false)
            audit.token
        }

        handler.handle(MsrpAuditAdvancementJob(auditToken))

        transactor.callPrimaryReadOnly { session ->
            assertThat(MsrpReviewAuditQueries.findByToken(session, auditToken).state).isEqualTo(MsrpReviewAuditState.IN_INITIAL_REVIEW)
        }
    }

    @Test
    fun `IN_SECONDARY_REVIEW with pending QA item - stays IN_SECONDARY_REVIEW`() {
        val auditToken = auditTestHelper.createAudit(brand, MsrpReviewAuditState.IN_SECONDARY_REVIEW)
        transactor.callPrimary { session ->
            createReviewItem(session, auditToken, qaReviewRequired = true, qaReviewDone = false)
        }

        handler.handle(MsrpAuditAdvancementJob(auditToken))

        transactor.callPrimaryReadOnly { session ->
            assertThat(MsrpReviewAuditQueries.findByToken(session, auditToken).state).isEqualTo(MsrpReviewAuditState.IN_SECONDARY_REVIEW)
        }
    }

    @Test
    fun `IN_SECONDARY_REVIEW with all QA items done - advances to REVIEWS_COMPLETED`() {
        val auditToken = auditTestHelper.createAudit(brand, MsrpReviewAuditState.IN_SECONDARY_REVIEW)
        transactor.callPrimary { session ->
            createReviewItem(session, auditToken, qaReviewRequired = true, qaReviewDone = true)
        }

        handler.handle(MsrpAuditAdvancementJob(auditToken))

        transactor.callPrimaryReadOnly { session ->
            val audit = MsrpReviewAuditQueries.findByToken(session, auditToken)
            assertThat(audit.state).isEqualTo(MsrpReviewAuditState.REVIEWS_COMPLETED)
            assertThat(audit.reviewsCompletedAt).isEqualTo(baseTime)
        }
    }

    @Test
    fun `REVIEWS_COMPLETED audit - no-op`() {
        val auditToken = auditTestHelper.createAudit(brand, MsrpReviewAuditState.REVIEWS_COMPLETED)

        handler.handle(MsrpAuditAdvancementJob(auditToken))

        transactor.callPrimaryReadOnly { session ->
            assertThat(MsrpReviewAuditQueries.findByToken(session, auditToken).state).isEqualTo(MsrpReviewAuditState.REVIEWS_COMPLETED)
        }
    }

    @Test
    fun `READY_FOR_BRAND audit - no-op`() {
        val auditToken = auditTestHelper.createAudit(brand, MsrpReviewAuditState.READY_FOR_BRAND)

        handler.handle(MsrpAuditAdvancementJob(auditToken))

        transactor.callPrimaryReadOnly { session ->
            assertThat(MsrpReviewAuditQueries.findByToken(session, auditToken).state).isEqualTo(MsrpReviewAuditState.READY_FOR_BRAND)
        }
    }

    @Test
    fun `all initial reviews done but one item is escalated - stays IN_INITIAL_REVIEW`() {
        val auditToken = transactor.callPrimary { session ->
            val audit = auditFactory.create(session, brand)
            createReviewItem(session, audit.token, initialReviewDone = true)
            createReviewItem(session, audit.token, initialReviewDone = true, escalated = true)
            audit.token
        }

        handler.handle(MsrpAuditAdvancementJob(auditToken))

        transactor.callPrimaryReadOnly { session ->
            assertThat(MsrpReviewAuditQueries.findByToken(session, auditToken).state).isEqualTo(MsrpReviewAuditState.IN_INITIAL_REVIEW)
        }
    }

    @Test
    fun `all sampled items reviewed and escalated item is de-escalated - advances to QA`() {
        stubBypassConfig(sampleSize = 2, autoVerify = 1, autoReject = 1, qaSampleSize = 2)
        val auditToken = transactor.callPrimary { session ->
            val audit = auditFactory.create(session, brand)
            createRequiredReviewItem(session, audit.token, matchesReference = true)
            val deEscalatedItem = createRequiredReviewItem(session, audit.token, matchesReference = false)
            deEscalatedItem.escalatedAt = baseTime.minusMinutes(15)
            deEscalatedItem.deEscalatedAt = baseTime.minusMinutes(5)
            session.update(deEscalatedItem)
            audit.token
        }

        handler.handle(MsrpAuditAdvancementJob(auditToken))

        transactor.callPrimaryReadOnly { session ->
            assertThat(MsrpReviewAuditQueries.findByToken(session, auditToken).state).isEqualTo(MsrpReviewAuditState.IN_SECONDARY_REVIEW)
        }
    }

    @Test
    fun `IN_SECONDARY_REVIEW all QA done but one item is escalated - stays IN_SECONDARY_REVIEW`() {
        val auditToken = auditTestHelper.createAudit(brand, MsrpReviewAuditState.IN_SECONDARY_REVIEW)
        transactor.callPrimary { session ->
            createReviewItem(session, auditToken, qaReviewRequired = true, qaReviewDone = true)
            createReviewItem(session, auditToken, escalated = true)
        }

        handler.handle(MsrpAuditAdvancementJob(auditToken))

        transactor.callPrimaryReadOnly { session ->
            assertThat(MsrpReviewAuditQueries.findByToken(session, auditToken).state).isEqualTo(MsrpReviewAuditState.IN_SECONDARY_REVIEW)
        }
    }

    @Test
    fun `every audit item was sampled and reviewed - advances to QA`() {
        stubBypassConfig(sampleSize = 2, autoVerify = 1, autoReject = 1, qaSampleSize = 2)
        val auditToken = transactor.callPrimary { session ->
            val audit = auditFactory.create(session, brand)
            createRequiredReviewItem(session, audit.token, matchesReference = true)
            createRequiredReviewItem(session, audit.token, matchesReference = false)
            audit.token
        }
        // Every item in the audit is in the sampled subset and has been reviewed, so the audit
        // advances regardless of the sample size or verify/reject thresholds. Both sampled items
        // are then selected for QA (their count equals qaSampleSize).

        handler.handle(MsrpAuditAdvancementJob(auditToken))

        transactor.callPrimaryReadOnly { session ->
            assertThat(MsrpReviewAuditQueries.findByToken(session, auditToken).state).isEqualTo(MsrpReviewAuditState.IN_SECONDARY_REVIEW)
            assertThat(countQaRequiredItems(session, auditToken)).isEqualTo(2L)
            // Every item was reviewed, so no bypass verdict is recorded.
            assertThat(countItemsWithBypassStatus(session, auditToken)).isEqualTo(0L)
        }
    }

    @Test
    fun `fewer reviewed sampled items than configured sample size - requires full initial review`() {
        stubBypassConfig(sampleSize = 3, autoVerify = 5, autoReject = 5)
        val auditToken = transactor.callPrimary { session ->
            val audit = auditFactory.create(session, brand)
            createRequiredReviewItem(session, audit.token, matchesReference = true)
            // Two extra unreviewed, unsampled items keep the reviewed sampled count below the total.
            createReviewItem(session, audit.token, initialReviewDone = false)
            createReviewItem(session, audit.token, initialReviewDone = false)
            audit.token
        }

        handler.handle(MsrpAuditAdvancementJob(auditToken))

        transactor.callPrimaryReadOnly { session ->
            assertThat(MsrpReviewAuditQueries.findByToken(session, auditToken).state).isEqualTo(MsrpReviewAuditState.IN_INITIAL_REVIEW)
            assertThat(countRequiredItems(session, auditToken)).isEqualTo(3L)
        }
    }

    @Test
    fun `reviewed sampled matches exceed auto-verify threshold - advances to QA and marks unreviewed items auto-verified`() {
        stubBypassConfig(sampleSize = 2, autoVerify = 1, autoReject = 5, qaSampleSize = 2)
        val (auditToken, unreviewedItemToken) = transactor.callPrimary { session ->
            val audit = auditFactory.create(session, brand)
            createRequiredReviewItem(session, audit.token, matchesReference = true)
            createRequiredReviewItem(session, audit.token, matchesReference = true)
            // Extra unreviewed item keeps the reviewed sampled count below the total, forcing the
            // threshold check instead of the all-items-reviewed shortcut.
            val unreviewedItem = createReviewItem(session, audit.token, initialReviewDone = false)
            audit.token to unreviewedItem.token
        }
        // Two sampled items matched the reference price, exceeding the auto-verify threshold of 1,
        // so the audit advances. QA then samples only from the 2 sampled items (both selected at
        // qaSampleSize).

        handler.handle(MsrpAuditAdvancementJob(auditToken))

        transactor.callPrimaryReadOnly { session ->
            assertThat(MsrpReviewAuditQueries.findByToken(session, auditToken).state).isEqualTo(MsrpReviewAuditState.IN_SECONDARY_REVIEW)
            assertThat(countQaRequiredItems(session, auditToken)).isEqualTo(2L)
            assertThat(MsrpReviewItemQueries.findByToken(session, unreviewedItemToken).initialReviewBypassStatus)
                .isEqualTo(MsrpReviewInitialReviewBypassStatus.AUTO_VERIFIED)
            // The reviewed sampled items keep their manual verdict rather than a bypass status.
            assertThat(countItemsWithBypassStatus(session, auditToken)).isEqualTo(1L)
        }
    }

    @Test
    fun `reviewed sampled mismatches exceed auto-reject threshold - advances to QA and marks unreviewed items auto-rejected`() {
        stubBypassConfig(sampleSize = 2, autoVerify = 5, autoReject = 1, qaSampleSize = 2)
        val (auditToken, unreviewedItemToken) = transactor.callPrimary { session ->
            val audit = auditFactory.create(session, brand)
            createRequiredReviewItem(session, audit.token, matchesReference = false)
            createRequiredReviewItem(session, audit.token, matchesReference = false)
            // Extra unreviewed item keeps the reviewed sampled count below the total, forcing the
            // threshold check instead of the all-items-reviewed shortcut.
            val unreviewedItem = createReviewItem(session, audit.token, initialReviewDone = false)
            audit.token to unreviewedItem.token
        }

        handler.handle(MsrpAuditAdvancementJob(auditToken))

        transactor.callPrimaryReadOnly { session ->
            assertThat(MsrpReviewAuditQueries.findByToken(session, auditToken).state).isEqualTo(MsrpReviewAuditState.IN_SECONDARY_REVIEW)
            assertThat(MsrpReviewItemQueries.findByToken(session, unreviewedItemToken).initialReviewBypassStatus)
                .isEqualTo(MsrpReviewInitialReviewBypassStatus.AUTO_REJECTED)
            assertThat(countItemsWithBypassStatus(session, auditToken)).isEqualTo(1L)
        }
    }

    @Test
    fun `full sample reviewed but neither verify nor reject threshold met - requires full initial review`() {
        stubBypassConfig(sampleSize = 2, autoVerify = 5, autoReject = 5)
        val auditToken = transactor.callPrimary { session ->
            val audit = auditFactory.create(session, brand)
            createRequiredReviewItem(session, audit.token, matchesReference = true)
            createRequiredReviewItem(session, audit.token, matchesReference = false)
            // Extra unreviewed item keeps the reviewed sampled count below the total.
            createReviewItem(session, audit.token, initialReviewDone = false)
            audit.token
        }

        handler.handle(MsrpAuditAdvancementJob(auditToken))

        transactor.callPrimaryReadOnly { session ->
            assertThat(MsrpReviewAuditQueries.findByToken(session, auditToken).state).isEqualTo(MsrpReviewAuditState.IN_INITIAL_REVIEW)
            assertThat(countRequiredItems(session, auditToken)).isEqualTo(3L)
        }
    }

    private fun stubBypassConfig(
        sampleSize: Int,
        autoVerify: Int,
        autoReject: Int,
        qaSampleSize: Int = 5,
    ) {
        settingsMutator.writeSingleValue(
            MsrpReviewSettings.MSRP_AUDIT_REVIEW_BYPASS_CONFIG,
            MsrpAuditReviewBypassConfig(
                initialReviewFixedPolicy = MsrpInitialReviewFixedBypassPolicy(
                    manualReviewSampleSize = sampleSize,
                    autoVerifyMatchThreshold = autoVerify,
                    autoRejectMismatchThreshold = autoReject,
                ),
                qaReviewFixedPolicy = MsrpQaReviewFixedBypassPolicy(
                    manualReviewSampleSize = qaSampleSize,
                ),
            ),
        )
    }

    private fun countRequiredItems(session: ReadSession, auditToken: Token<MSRP_REVIEW_AUDIT>): Long =
        session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
            addEq(items.auditToken, auditToken)
            addEq(items.initialReviewRequired, true)
        }.rowCount()

    /**
     * Creates a review item sampled into the bypass's required subset, with a single linked
     * product option whose reference MSRP either matches or differs from the reviewed price.
     */
    private fun createRequiredReviewItem(
        session: WriteSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        matchesReference: Boolean,
    ): DbMsrpReviewItem {
        val referenceMsrp = FaireMoney(amountCents = 1_000L, currency = "USD")
        val observedPrice = if (matchesReference) referenceMsrp else FaireMoney(amountCents = 2_000L, currency = "USD")
        val dbPrice = priceFactory.create(
            session = session,
            productOptionToken = Token.generate(),
            productToken = Token.generate(),
            brandToken = brand,
            referenceMsrp = referenceMsrp,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            pageOptionToken = "page-option-token",
            canonicalCrawlToken = "crawl-${Token.generate<MSRP_REVIEW_AUDIT>().id}",
            capturedAt = baseTime.minusDays(1),
            status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
        )
        val item = reviewItemFactory.create(session, auditToken).apply {
            initialReviewRequired = true
            initialReviewCompletedAt = baseTime.minusHours(1)
            observedPriceMinor = observedPrice.amountCents
            observedPriceCurrency = observedPrice.currency!!.toCurrencyUnit()
        }
        session.update(item)
        reviewItemProductOptionFactory.create(
            session = session,
            reviewItemToken = item.token,
            productOptionToken = dbPrice.productOptionToken,
            productUniversePriceToken = dbPrice.token,
        )
        return item
    }

    private fun countQaRequiredItems(session: ReadSession, auditToken: Token<MSRP_REVIEW_AUDIT>): Long =
        session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
            addEq(items.auditToken, auditToken)
            addEq(items.qaReviewRequired, true)
        }.rowCount()

    private fun countItemsWithBypassStatus(session: ReadSession, auditToken: Token<MSRP_REVIEW_AUDIT>): Long =
        session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
            addEq(items.auditToken, auditToken)
            addIsNotNull(items.initialReviewBypassStatus)
        }.rowCount()

    private fun createReviewItem(
        session: WriteSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        initialReviewDone: Boolean = false,
        initialReviewRequired: Boolean = false,
        qaReviewRequired: Boolean = false,
        qaReviewDone: Boolean = false,
        escalated: Boolean = false,
    ): DbMsrpReviewItem {
        val item = reviewItemFactory.create(session, auditToken)
        if (initialReviewDone) {
            item.initialReviewCompletedAt = baseTime.minusHours(1)
        }
        if (initialReviewRequired) {
            item.initialReviewRequired = true
        }
        if (qaReviewRequired) {
            item.qaReviewRequired = true
        }
        if (qaReviewDone) {
            item.qaReviewCompletedAt = baseTime.minusMinutes(30)
        }
        if (escalated) {
            item.escalatedAt = baseTime.minusMinutes(15)
        }
        session.update(item)
        return item
    }
}
