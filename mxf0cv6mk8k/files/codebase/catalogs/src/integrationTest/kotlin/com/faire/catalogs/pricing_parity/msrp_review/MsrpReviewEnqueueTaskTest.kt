package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.MsrpReviewAuditTestHelper
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAuditTable
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOption
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOptionTable
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemTable
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPriceTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.brand_penalty.FakeBrandPenaltyRPCServiceClient
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpReviewEnqueueJob
import com.faire.catalogs.pricing_parity.msrp_review.task.MsrpReviewEnqueueTask
import com.faire.catalogs.settings.MsrpReviewSettings
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_POST_AUDIT_COOLOFF_DAYS
import com.faire.common.TestRandoms
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.msrp_review.MsrpAuditReviewBypassConfig
import com.faire.proto.pricing_parity.msrp_review.MsrpInitialReviewFixedBypassPolicy
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BRANDS_UNAVAILABLE_MESSAGE = "brands service unavailable"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewEnqueueTaskTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var auditHelper: MsrpReviewAuditTestHelper

    @Inject
    private lateinit var reviewItemFactory: DbMsrpReviewItem.Factory

    @Inject
    private lateinit var reviewItemProductOptionFactory: DbMsrpReviewItemProductOption.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var randoms: TestRandoms

    @Inject
    private lateinit var brandPenaltyRPCServiceClient: FakeBrandPenaltyRPCServiceClient

    @Inject
    private lateinit var msrpReviewEnqueueJobHandler: MsrpReviewEnqueueJobHandler

    private val baseTime: DateTime = DateTime.parse("2026-05-20T00:00:00Z")

    @BeforeEach
    fun setUp() {
        // Run published MsrpReviewEnqueueJobs inline so DB-state assertions can run after
        // taskRunner.runTask<MsrpReviewEnqueueTask>() returns.
        jobPublisher.runJobs(shouldRunJobs = true)
        TestInfoAppender.reset()
        TestErrorAppender.reset()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `empty source table short-circuits with a zero-options completed log`() {
        taskRunner.runTask<MsrpReviewEnqueueTask>()

        val logs = takeMsrpInfoLogs()
        assertThat(logs).containsExactly("msrp_enqueue_tick_completed")
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `groups options on the same product with the same referenceMsrp under one review`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        transactor.callPrimary { session ->
            repeat(3) { seedReviewRequiredRow(session, product, brand, baseTime.plusMinutes(it)) }
        }

        taskRunner.runTask<MsrpReviewEnqueueTask>()

        transactor.callPrimaryReadOnly { session ->
            val dbAudits = findAuditsForBrand(session, brand)
            assertThat(dbAudits).hasSize(1)
            val dbAudit = dbAudits.single()
            assertThat(dbAudit.state).isEqualTo(MsrpReviewAuditState.IN_INITIAL_REVIEW)

            val dbReviews = findReviewsForAudit(session, dbAudit.token)
            assertThat(dbReviews).hasSize(1)
            val dbReviewOptions = findReviewOptionsForReviews(session, dbReviews.map { it.token })
            assertThat(dbReviewOptions).hasSize(3)
        }
        assertThat(takeMsrpInfoLogs().filter { it == "msrp_enqueue_tick_completed" }).hasSize(1)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `splits options into separate reviews when referenceMsrp amount, currency, or product differs`() {
        val brand = Token.generate<BRAND>()
        val productA = Token.generate<PRODUCT>()
        val productB = Token.generate<PRODUCT>()
        transactor.callPrimary { session ->
            seedReviewRequiredRow(session, productA, brand, baseTime)
            seedReviewRequiredRow(session, productA, brand, baseTime.plusMinutes(1))
            seedReviewRequiredRow(
                session,
                productA,
                brand,
                baseTime.plusMinutes(2),
                referenceMsrp = FaireMoney(amountCents = 2000L, currency = "USD"),
            )
            seedReviewRequiredRow(
                session,
                productA,
                brand,
                baseTime.plusMinutes(3),
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "EUR"),
            )
            seedReviewRequiredRow(session, productB, brand, baseTime.plusMinutes(4))
        }

        taskRunner.runTask<MsrpReviewEnqueueTask>()

        transactor.callPrimaryReadOnly { session ->
            val auditToken = findAuditTokenForBrand(session, brand)
            val dbReviews = findReviewsForAudit(session, auditToken)
            assertThat(dbReviews).hasSize(4)
            val dbReviewOptions = findReviewOptionsForReviews(session, dbReviews.map { it.token })
            assertThat(dbReviewOptions).hasSize(5)
            val reviewFanout = dbReviewOptions.groupBy { it.reviewItemToken }.mapValues { it.value.size }.values
            assertThat(reviewFanout).containsExactlyInAnyOrder(2, 1, 1, 1)
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `reuses an existing IN_INITIAL_REVIEW audit instead of creating a duplicate`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        val existingAuditToken = auditHelper.createAudit(brand)
        transactor.callPrimary { session ->
            repeat(2) { seedReviewRequiredRow(session, product, brand, baseTime.plusMinutes(it)) }
        }

        taskRunner.runTask<MsrpReviewEnqueueTask>()

        transactor.callPrimaryReadOnly { session ->
            val dbAudits = findAuditsForBrand(session, brand)
            assertThat(dbAudits).hasSize(1)
            assertThat(dbAudits.single().token).isEqualTo(existingAuditToken)
            val dbReviews = findReviewsForAudit(session, existingAuditToken)
            assertThat(dbReviews).hasSize(1)
            val dbReviewOptions = findReviewOptionsForReview(session, dbReviews.single().token)
            assertThat(dbReviewOptions).hasSize(2)
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `fresher price for an option already on a review re-points the row and invalidates the previous price`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        val option = Token.generate<PRODUCT_OPTION>()
        val dbOlderPrice = transactor.callPrimary { session ->
            seedReviewRequiredRow(session, product, brand, baseTime, productOptionToken = option)
        }

        taskRunner.runTask<MsrpReviewEnqueueTask>()

        val (auditTokenAfterFirstRun, firstRunItemRowToken) = transactor.callPrimaryReadOnly { session ->
            val auditToken = findAuditTokenForBrand(session, brand)
            val reviewOptionToken = findReviewOptionForPrice(session, dbOlderPrice.token).reviewItemToken
            auditToken to reviewOptionToken
        }

        val dbNewerPrice = transactor.callPrimary { session ->
            seedReviewRequiredRow(session, product, brand, baseTime.plusHours(1), productOptionToken = option)
        }
        TestInfoAppender.reset()
        TestErrorAppender.reset()

        taskRunner.runTask<MsrpReviewEnqueueTask>()

        transactor.callPrimaryReadOnly { session ->
            val dbAuditsAfterSecondRun = findAuditsForBrand(session, brand)
            assertThat(dbAuditsAfterSecondRun).hasSize(1)
            assertThat(dbAuditsAfterSecondRun.single().token).isEqualTo(auditTokenAfterFirstRun)
            assertThat(findReviewsForAudit(session, auditTokenAfterFirstRun)).hasSize(1)

            val dbReviewOptionAfterRereview =
                findReviewOptionForReviewAndOption(session, firstRunItemRowToken, option)
            assertThat(dbReviewOptionAfterRereview.productUniversePriceToken).isEqualTo(dbNewerPrice.token)
            assertThat(findPriceByToken(session, dbOlderPrice.token).status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `a new option on the same product at the same MSRP folds into the existing review across task runs`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        val firstOption = Token.generate<PRODUCT_OPTION>()
        val secondOption = Token.generate<PRODUCT_OPTION>()
        transactor.callPrimary { session ->
            seedReviewRequiredRow(session, product, brand, baseTime, productOptionToken = firstOption)
        }

        taskRunner.runTask<MsrpReviewEnqueueTask>()

        val (auditToken, firstRunReviewToken) = transactor.callPrimaryReadOnly { session ->
            val auditToken = findAuditTokenForBrand(session, brand)
            auditToken to findReviewsForAudit(session, auditToken).single().token
        }

        transactor.callPrimary { session ->
            seedReviewRequiredRow(session, product, brand, baseTime.plusMinutes(1), productOptionToken = secondOption)
        }
        TestInfoAppender.reset()
        TestErrorAppender.reset()

        taskRunner.runTask<MsrpReviewEnqueueTask>()

        transactor.callPrimaryReadOnly { session ->
            val dbReviewsAfterSecondRun = findReviewsForAudit(session, auditToken)
            assertThat(dbReviewsAfterSecondRun).hasSize(1)
            assertThat(dbReviewsAfterSecondRun.single().token).isEqualTo(firstRunReviewToken)
            val dbReviewOptions = findReviewOptionsForReview(session, firstRunReviewToken)
            assertThat(dbReviewOptions.map { it.productOptionToken })
                .containsExactlyInAnyOrder(firstOption, secondOption)
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `second task run does not create duplicate reviews for already queued candidate prices`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        transactor.callPrimary { session ->
            seedReviewRequiredRow(session, product, brand, baseTime)
            seedReviewRequiredRow(session, product, brand, baseTime.plusMinutes(1))
        }
        taskRunner.runTask<MsrpReviewEnqueueTask>()
        val (auditToken, reviewCountAfterFirstRun) = transactor.callPrimaryReadOnly { session ->
            val auditToken = findAuditTokenForBrand(session, brand)
            auditToken to findReviewsForAudit(session, auditToken).size.toLong()
        }

        TestInfoAppender.reset()
        TestErrorAppender.reset()
        taskRunner.runTask<MsrpReviewEnqueueTask>()
        transactor.callPrimaryReadOnly { session ->
            val reviewCountAfterSecondRun = findReviewsForAudit(session, auditToken).size.toLong()
            assertThat(reviewCountAfterSecondRun).isEqualTo(reviewCountAfterFirstRun)
        }
        assertThat(takeMsrpInfoLogs()).contains("msrp_enqueue_tick_completed")
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `IN_INITIAL_REVIEW audit absorbs every candidate as a new review when neither the option nor its grouping is already there`() {
        val brand = Token.generate<BRAND>()
        val productA = Token.generate<PRODUCT>()
        val productB = Token.generate<PRODUCT>()
        val priorAuditToken = auditHelper.createAudit(brand)
        transactor.callPrimary { session ->
            seedReviewRequiredRow(session, productA, brand, baseTime)
            seedReviewRequiredRow(session, productB, brand, baseTime.plusMinutes(1))
        }

        taskRunner.runTask<MsrpReviewEnqueueTask>()

        transactor.callPrimaryReadOnly { session ->
            val dbAudits = findAuditsForBrand(session, brand)
            assertThat(dbAudits).hasSize(1)
            assertThat(dbAudits.single().token).isEqualTo(priorAuditToken)

            val dbReviews = findReviewsForAudit(session, priorAuditToken)
            assertThat(dbReviews).hasSize(2)
            val dbReviewOptions = findReviewOptionsForReviews(session, dbReviews.map { it.token })
            assertThat(dbReviewOptions).hasSize(2)
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `IN_SECONDARY_REVIEW audit replaces the existing review-option price for the same option`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        val option = Token.generate<PRODUCT_OPTION>()
        val activeAuditToken = auditHelper.createAudit(brand, MsrpReviewAuditState.IN_SECONDARY_REVIEW)
        val (activeReviewToken, dbOlderPrice) = transactor.callPrimary { session ->
            val dbOlderPrice = seedReviewRequiredRow(
                session,
                product,
                brand,
                baseTime.minusHours(2),
                productOptionToken = option,
            )
            val dbReview = reviewItemFactory.create(session = session, auditToken = activeAuditToken)
            reviewItemProductOptionFactory.create(
                session = session,
                reviewItemToken = dbReview.token,
                productOptionToken = option,
                productUniversePriceToken = dbOlderPrice.token,
            )
            dbReview.token to dbOlderPrice
        }
        val dbNewerPrice = transactor.callPrimary { session ->
            seedReviewRequiredRow(session, product, brand, baseTime, productOptionToken = option)
        }
        TestInfoAppender.reset()
        TestErrorAppender.reset()

        taskRunner.runTask<MsrpReviewEnqueueTask>()

        transactor.callPrimaryReadOnly { session ->
            val dbAudits = findAuditsForBrand(session, brand)
            assertThat(dbAudits).hasSize(1)
            assertThat(dbAudits.single().token).isEqualTo(activeAuditToken)

            val dbReviewOptionRow = findReviewOptionForReviewAndOption(session, activeReviewToken, option)
            assertThat(dbReviewOptionRow.productUniversePriceToken).isEqualTo(dbNewerPrice.token)
            assertThat(findPriceByToken(session, dbOlderPrice.token).status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `IN_SECONDARY_REVIEW audit not covering the candidate option invalidates the candidate price and does not create a new audit`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        val activeAuditToken = auditHelper.createAudit(brand, MsrpReviewAuditState.IN_SECONDARY_REVIEW)
        val dbCandidatePrice = transactor.callPrimary { session ->
            seedReviewRequiredRow(session, product, brand, baseTime)
        }

        taskRunner.runTask<MsrpReviewEnqueueTask>()

        transactor.callPrimaryReadOnly { session ->
            // No new audit minted, the existing IN_SECONDARY_REVIEW audit is untouched, no new reviews.
            val dbAudits = findAuditsForBrand(session, brand)
            assertThat(dbAudits).hasSize(1)
            assertThat(dbAudits.single().token).isEqualTo(activeAuditToken)
            assertThat(findReviewsForAudit(session, activeAuditToken)).isEmpty()

            // The candidate's own REVIEW_REQUIRED row is moved to INVALID.
            assertThat(findPriceByToken(session, dbCandidatePrice.token).status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `REVIEWS_COMPLETED audit does not accept any candidate and invalidates every candidate price`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        val activeAuditToken = auditHelper.createAudit(brand, MsrpReviewAuditState.REVIEWS_COMPLETED)
        val dbCandidatePrices = transactor.callPrimary { session ->
            listOf(
                seedReviewRequiredRow(session, product, brand, baseTime),
                seedReviewRequiredRow(session, product, brand, baseTime.plusMinutes(1)),
            )
        }

        taskRunner.runTask<MsrpReviewEnqueueTask>()

        transactor.callPrimaryReadOnly { session ->
            val dbAudits = findAuditsForBrand(session, brand)
            assertThat(dbAudits).hasSize(1)
            assertThat(dbAudits.single().token).isEqualTo(activeAuditToken)
            assertThat(findReviewsForAudit(session, activeAuditToken)).isEmpty()

            for (dbCandidatePrice in dbCandidatePrices) {
                assertThat(findPriceByToken(session, dbCandidatePrice.token).status)
                    .isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
            }
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `brand with no active audit gets a single new IN_INITIAL_REVIEW audit that hosts every candidate as a new review`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        // An older READY_FOR_BRAND audit does not block creating a new one — it's already
        // handed off to the brand and so no longer in flight.
        auditHelper.createAudit(brand, MsrpReviewAuditState.READY_FOR_BRAND)
        transactor.callPrimary { session ->
            seedReviewRequiredRow(session, product, brand, baseTime)
            seedReviewRequiredRow(session, product, brand, baseTime.plusMinutes(1))
        }

        taskRunner.runTask<MsrpReviewEnqueueTask>()

        transactor.callPrimaryReadOnly { session ->
            val dbAudits = findAuditsForBrand(session, brand)
            assertThat(dbAudits).hasSize(2)
            val dbActiveAudits = dbAudits.filter { it.state != MsrpReviewAuditState.READY_FOR_BRAND }
            assertThat(dbActiveAudits).hasSize(1)
            assertThat(dbActiveAudits.single().state).isEqualTo(MsrpReviewAuditState.IN_INITIAL_REVIEW)

            val dbReviews = findReviewsForAudit(session, dbActiveAudits.single().token)
            assertThat(dbReviews).hasSize(1)
            assertThat(findReviewOptionsForReview(session, dbReviews.single().token)).hasSize(2)
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `brand-eligibility filter invalidates cool-off brands and assigns only eligible brands`() {
        clock.setNow(baseTime)
        settingsMutator.writeSingleValue(MSRP_POST_AUDIT_COOLOFF_DAYS, 30)
        val coolOffBrand = Token.generate<BRAND>()
        val eligibleBrand = Token.generate<BRAND>()
        // coolOffBrand's most recent audit was handed off 5 days ago, inside the 30-day window.
        val coolOffAuditToken = auditHelper.createAudit(coolOffBrand, MsrpReviewAuditState.READY_FOR_BRAND)
        val (coolOffPrice, eligiblePrice) = transactor.callPrimary { session ->
            session.createYawnCriteria(DbMsrpReviewAuditTable) { audit ->
                addEq(audit.token, coolOffAuditToken)
            }.uniqueResult()!!.readyForBrandAt = baseTime.minusDays(5)
            seedReviewRequiredRow(session, Token.generate(), coolOffBrand, baseTime) to
                seedReviewRequiredRow(session, Token.generate(), eligibleBrand, baseTime)
        }

        taskRunner.runTask<MsrpReviewEnqueueTask>()

        transactor.callPrimaryReadOnly { session ->
            // In post-audit cool-off: invalidated, no new audit beyond the pre-existing READY_FOR_BRAND one.
            assertThat(findAuditsForBrand(session, coolOffBrand).map { it.state })
                .containsExactly(MsrpReviewAuditState.READY_FOR_BRAND)
            val dbCoolOffRow = findPriceByToken(session, coolOffPrice.token)
            assertThat(dbCoolOffRow.status).isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
            assertThat(dbCoolOffRow.reviewStatus)
                .isEqualTo(ProductUniverseProductOptionPriceReviewStatus.SKIPPED_POST_REVIEW_COOL_OFF)

            // Eligible: queued onto a new IN_INITIAL_REVIEW audit, price stamped as selected.
            val dbEligibleAudits = findAuditsForBrand(session, eligibleBrand)
            assertThat(dbEligibleAudits).hasSize(1)
            assertThat(dbEligibleAudits.single().state).isEqualTo(MsrpReviewAuditState.IN_INITIAL_REVIEW)
            assertThat(findReviewsForAudit(session, dbEligibleAudits.single().token)).hasSize(1)
            val dbEligibleRow = findPriceByToken(session, eligiblePrice.token)
            assertThat(dbEligibleRow.status).isEqualTo(ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED)
            assertThat(dbEligibleRow.reviewStatus)
                .isEqualTo(ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_SELECTED)
        }
    }

    @Test
    fun `fully-created audit gets exactly manualReviewSampleSize items marked`() {
        setSampleSize(2)
        val brand = Token.generate<BRAND>()
        transactor.callPrimary { session ->
            repeat(5) { seedReviewRequiredRow(session, Token.generate(), brand, baseTime.plusMinutes(it)) }
        }
        randoms.enqueueNextIntValues(0, 0)

        taskRunner.runTask<MsrpReviewEnqueueTask>()

        transactor.callPrimaryReadOnly { session ->
            val auditToken = findAuditTokenForBrand(session, brand)
            assertThat(countInitialReviewRequiredItems(session, auditToken)).isEqualTo(2L)
        }
    }

    @Test
    fun `brand whose only audit is in IN_SECONDARY_REVIEW is not sampled`() {
        val brand = Token.generate<BRAND>()
        val product = Token.generate<PRODUCT>()
        auditHelper.createAudit(brand, MsrpReviewAuditState.IN_SECONDARY_REVIEW)
        transactor.callPrimary { session ->
            seedReviewRequiredRow(session, product, brand, baseTime)
        }

        taskRunner.runTask<MsrpReviewEnqueueTask>()

        transactor.callPrimaryReadOnly { session ->
            findAuditsForBrand(session, brand).forEach { dbAudit ->
                assertThat(countInitialReviewRequiredItems(session, dbAudit.token)).isEqualTo(0L)
            }
        }
    }

    @Test
    fun `audit already having sampled items requires every item once it expands with a new item`() {
        setSampleSize(1)
        val brand = Token.generate<BRAND>()
        val productA = Token.generate<PRODUCT>()
        val productB = Token.generate<PRODUCT>()
        transactor.callPrimary { session ->
            seedReviewRequiredRow(session, productA, brand, baseTime)
        }
        randoms.enqueueNextIntValues(0)

        taskRunner.runTask<MsrpReviewEnqueueTask>()

        val auditToken = transactor.callPrimaryReadOnly { session -> findAuditTokenForBrand(session, brand) }
        assertThat(
            transactor.callPrimaryReadOnly { session ->
                countInitialReviewRequiredItems(session, auditToken)
            },
        ).isEqualTo(1L)

        transactor.callPrimary { session ->
            seedReviewRequiredRow(session, productB, brand, baseTime.plusHours(1))
        }

        taskRunner.runTask<MsrpReviewEnqueueTask>()

        // Once an audit has been sampled, every item is required for review going forward, to avoid
        // bias toward the original, now-unrepresentative subset as the audit expands with new items.
        transactor.callPrimaryReadOnly { session ->
            assertThat(countInitialReviewRequiredItems(session, auditToken)).isEqualTo(2L)
        }
    }

    @Test
    fun `downranked brand has its prices invalidated instead of being queued for review`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        val downrankedBrand = Token.generate<BRAND>()
        val eligibleBrand = Token.generate<BRAND>()
        brandPenaltyRPCServiceClient.addPenalty(brandToken = downrankedBrand)
        val (downrankedPrice, eligiblePrice) = transactor.callPrimary { session ->
            seedReviewRequiredRow(session, Token.generate(), downrankedBrand, baseTime).token to
                seedReviewRequiredRow(session, Token.generate(), eligibleBrand, baseTime).token
        }

        taskRunner.runTask<MsrpReviewEnqueueTask>()

        transactor.callPrimaryReadOnly { session ->
            with(findPriceByToken(session, downrankedPrice)) {
                assertThat(status).isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
                assertThat(reviewStatus)
                    .isEqualTo(ProductUniverseProductOptionPriceReviewStatus.SKIPPED_BRAND_DOWNRANKED)
            }
            assertThat(findAuditsForBrand(session, downrankedBrand)).isEmpty()
            assertThat(findAuditsForBrand(session, eligibleBrand)).hasSize(1)
            assertThat(findPriceByToken(session, eligiblePrice).reviewStatus)
                .isNotEqualTo(ProductUniverseProductOptionPriceReviewStatus.SKIPPED_BRAND_DOWNRANKED)
        }
    }

    @Test
    fun `brands service failure fails the job without queuing or invalidating any price`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        val brand = Token.generate<BRAND>()
        brandPenaltyRPCServiceClient.failAllCalls { IllegalStateException(BRANDS_UNAVAILABLE_MESSAGE) }
        val priceToken = transactor.callPrimary { session ->
            seedReviewRequiredRow(session, Token.generate(), brand, baseTime).token
        }

        assertThatThrownBy { msrpReviewEnqueueJobHandler.handle(MsrpReviewEnqueueJob()) }
            .hasMessage(BRANDS_UNAVAILABLE_MESSAGE)

        transactor.callPrimaryReadOnly { session ->
            with(findPriceByToken(session, priceToken)) {
                assertThat(status).isEqualTo(ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED)
                assertThat(reviewStatus).isNull()
            }
            assertThat(findAuditsForBrand(session, brand)).isEmpty()
        }
    }

    private fun seedReviewRequiredRow(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        capturedAt: DateTime,
        productOptionToken: Token<PRODUCT_OPTION> = Token.generate(),
        referenceMsrp: FaireMoney = FaireMoney(amountCents = 1000L, currency = "USD"),
    ): DbCatalogProductUniverseProductOptionPrice {
        return priceFactory.create(
            session = session,
            productOptionToken = productOptionToken,
            productToken = productToken,
            brandToken = brandToken,
            referenceMsrp = referenceMsrp,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            pageOptionToken = null,
            canonicalCrawlToken = null,
            capturedAt = capturedAt,
            status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
        )
    }

    private fun countInitialReviewRequiredItems(session: ReadSession, auditToken: Token<MSRP_REVIEW_AUDIT>): Long =
        MsrpReviewItemQueries.countInitialReviewRequiredItemsByAuditToken(session, setOf(auditToken))[auditToken] ?: 0L

    private fun findAuditsForBrand(session: ReadSession, brand: Token<BRAND>): List<DbMsrpReviewAudit> =
        session.createYawnCriteria(DbMsrpReviewAuditTable) { audit -> addEq(audit.brandToken, brand) }.list()

    private fun findAuditTokenForBrand(session: ReadSession, brand: Token<BRAND>): Token<MSRP_REVIEW_AUDIT> =
        session.createYawnCriteria(DbMsrpReviewAuditTable) { audit -> addEq(audit.brandToken, brand) }
            .uniqueResult()!!.token

    private fun findReviewsForAudit(
        session: ReadSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
    ): List<DbMsrpReviewItem> =
        session.createYawnCriteria(DbMsrpReviewItemTable) { review -> addEq(review.auditToken, auditToken) }.list()

    private fun findReviewOptionsForReview(
        session: ReadSession,
        reviewToken: Token<MSRP_REVIEW_ITEM>,
    ): List<DbMsrpReviewItemProductOption> =
        session.createYawnCriteria(DbMsrpReviewItemProductOptionTable) { row ->
            addEq(row.cid.reviewItemToken, reviewToken)
        }.list()

    private fun findReviewOptionsForReviews(
        session: ReadSession,
        reviewTokens: Collection<Token<MSRP_REVIEW_ITEM>>,
    ): List<DbMsrpReviewItemProductOption> =
        session.createYawnCriteria(DbMsrpReviewItemProductOptionTable) { row ->
            addIn(row.cid.reviewItemToken, reviewTokens)
        }.list()

    private fun findReviewOptionForPrice(
        session: ReadSession,
        priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    ): DbMsrpReviewItemProductOption =
        session.createYawnCriteria(DbMsrpReviewItemProductOptionTable) { row ->
            addEq(row.productUniversePriceToken, priceToken)
        }.uniqueResult()!!

    private fun findReviewOptionForReviewAndOption(
        session: ReadSession,
        reviewToken: Token<MSRP_REVIEW_ITEM>,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): DbMsrpReviewItemProductOption =
        session.createYawnCriteria(DbMsrpReviewItemProductOptionTable) { row ->
            addEq(row.cid.reviewItemToken, reviewToken)
            addEq(row.cid.productOptionToken, productOptionToken)
        }.uniqueResult()!!

    private fun findPriceByToken(
        session: ReadSession,
        priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    ): DbCatalogProductUniverseProductOptionPrice =
        session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.token, priceToken)
        }.uniqueResult()!!

    private fun takeMsrpInfoLogs(): List<String> =
        TestInfoAppender.takeMessages().filter { it.startsWith("msrp_") }

    private fun setSampleSize(n: Int) {
        settingsMutator.writeSingleValue(
            MsrpReviewSettings.MSRP_AUDIT_REVIEW_BYPASS_CONFIG,
            MsrpAuditReviewBypassConfig(
                initialReviewFixedPolicy = MsrpInitialReviewFixedBypassPolicy(manualReviewSampleSize = n),
            ),
        )
    }
}
