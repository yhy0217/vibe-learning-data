package com.faire.catalogs.pricing_parity.msrp_review.audit
import com.faire.brands.BrandEvent
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAuditTable
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOptionTable
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoPriceReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.msrp_review.MsrpAuditAdvancementJobHandler
import com.faire.catalogs.pricing_parity.msrp_review.MsrpReviewEnqueueJobHandler
import com.faire.catalogs.pricing_parity.msrp_review.MsrpReviewOutputJobHandler
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpAuditAdvancementJob
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpReviewEnqueueJob
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpReviewOutputJob
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_AUDIT_REVIEW_BYPASS_CONFIG
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.TestRandoms
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.UserRole
import com.faire.proto.pricing_parity.msrp_review.MsrpQaReviewFixedBypassPolicy
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Shared primitives for building MSRP review audits through the real production flow: seeding
 * candidate prices, running the enqueue/advancement/output jobs, resolving audit and item tokens,
 * and producing the review decisions and QA-sampling steering that each audit builder composes.
 *
 * The per-audit-type builders ([InitialReviewAuditTestScenarioBuilder],
 * [SecondaryReviewAuditTestScenarioBuilder], [CompletedReviewAuditTestScenarioBuilder],
 * [ReadyForBrandAuditTestScenarioBuilder]) delegate every DB touch and endpoint call here, so the
 * flow logic lives in one place and each builder only orchestrates the sequence of steps that shapes
 * its audit.
 */
@Singleton
class MsrpReviewTestScenarioUtils @Inject internal constructor(
    private val adminUserTesterFactory: AdminUserTester.Factory,
    private val brandBuilderProvider: Provider<BrandBuilder>,
    private val productBuilderProvider: Provider<ProductBuilder>,
    private val priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory,
    private val enqueueJobHandler: MsrpReviewEnqueueJobHandler,
    private val advancementJobHandler: MsrpAuditAdvancementJobHandler,
    private val outputJobHandler: MsrpReviewOutputJobHandler,
    private val transactor: Transactor,
    private val clock: TestClock,
    private val settings: Settings,
    private val settingsMutator: SettingsMutator,
    private val testRandoms: TestRandoms,
) {
    companion object {
        /** Decision baked into the no-match item during its initial review. */
        val INITIAL_NO_MATCH_REASON = MsrpReviewNoMatchReason.SKU

        /** Decision baked into the no-price item during its initial review. */
        val INITIAL_NO_PRICE_REASON = MsrpReviewNoPriceReason.PRICE_MISSING_FROM_SOURCE

        /** Currency baked into the price-and-case-size item during its initial review. */
        const val INITIAL_OBSERVED_CURRENCY = "USD"

        /** Price minor units baked into the price-and-case-size item during its initial review. */
        const val INITIAL_OBSERVED_PRICE_MINOR = 1_000L

        /** Case size baked into the price-and-case-size item during its initial review. */
        const val INITIAL_OBSERVED_CASE_SIZE = 6L

        /** Observed price minor units that differ from [REFERENCE_MSRP], producing a reference-price mismatch. */
        private const val MISMATCH_OBSERVED_PRICE_MINOR = 2_000L

        private val REFERENCE_MSRP = FaireMoney(amountCents = 1_000L, currency = "USD")
    }

    /** An admin holding the initial-review queue role, who makes initial review decisions. */
    fun createInitialReviewer(): AdminUserTester =
        adminUserTesterFactory.create(additionalRoles = setOf(UserRole.INITIAL_REVIEWER_OF_MSRP_PRICING))

    /** An admin holding the QA-review queue role, who makes QA review decisions. */
    fun createQaReviewer(): AdminUserTester =
        adminUserTesterFactory.create(additionalRoles = setOf(UserRole.QA_REVIEWER_OF_MSRP_PRICING))

    /**
     * An admin with no review-queue role, used for ops-only edits such as de-escalation that are
     * gated on admin ops permission rather than a reviewer role.
     */
    fun createOpsReviewer(): AdminUserTester = adminUserTesterFactory.create()

    internal fun createBrand(): BrandEvent = brandBuilderProvider.get().build()

    /** Turns the seeded candidate prices into review items on freshly created audits. */
    internal fun enqueueReviewItems() {
        enqueueJobHandler.handle(MsrpReviewEnqueueJob())
    }

    /** Runs the advancement state machine once for an audit. */
    internal fun runAdvancement(auditToken: Token<MSRP_REVIEW_AUDIT>) {
        advancementJobHandler.handle(MsrpAuditAdvancementJob(auditToken))
    }

    /** Runs the writeback job that hands a reviews-completed audit off to the brand. */
    internal fun runOutput(auditToken: Token<MSRP_REVIEW_AUDIT>) {
        outputJobHandler.handle(MsrpReviewOutputJob(auditToken))
    }

    /**
     * Runs [block] with the initial-review bypass sample size temporarily narrowed to [sampleSize],
     * restoring the previous bypass config afterward. Used to make the sampler mark an exact number
     * of items review-required when seeding a partially-sampled bypass audit.
     */
    internal fun <T> withInitialReviewSampleSize(sampleSize: Int, block: () -> T): T {
        val previousBypassConfig = settings.get(MSRP_AUDIT_REVIEW_BYPASS_CONFIG)
        settingsMutator.writeSingleValue(
            MSRP_AUDIT_REVIEW_BYPASS_CONFIG,
            previousBypassConfig.copy(
                initialReviewFixedPolicy = requireNotNull(previousBypassConfig.initialReviewFixedPolicy)
                    .copy(manualReviewSampleSize = sampleSize),
            ),
        )
        return try {
            block()
        } finally {
            settingsMutator.writeSingleValue(MSRP_AUDIT_REVIEW_BYPASS_CONFIG, previousBypassConfig)
        }
    }

    internal fun seedReviewRequiredPrices(
        brand: BrandEvent,
        count: Int,
    ): List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>> {
        val products = List(count) { productBuilderProvider.get().build(brand) }
        return transactor.callPrimary { session ->
            buildList {
                for (product in products) {
                    add(
                        priceFactory.create(
                            session = session,
                            productOptionToken = product.options.single().token!!.toToken(),
                            productToken = product.token!!.toToken(),
                            brandToken = brand.token,
                            referenceMsrp = REFERENCE_MSRP,
                            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                            pageOptionToken = null,
                            canonicalCrawlToken = null,
                            capturedAt = clock.currentDateTime(),
                            status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
                            sourceUrl = ProductUniverseProductOptionPriceTestHelper.FAKE_SOURCE_URL,
                            sourceProductOptionName = ProductUniverseProductOptionPriceTestHelper
                                .FAKE_SOURCE_PRODUCT_OPTION_NAME,
                        ).token,
                    )
                    clock.advance(1_000L)
                }
            }
        }
    }

    internal fun findActiveAuditToken(brand: BrandEvent): Token<MSRP_REVIEW_AUDIT> =
        transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbMsrpReviewAuditTable) { audit ->
                addEq(audit.brandToken, brand.token)
            }.uniqueResult()!!.token
        }

    internal fun findReviewItemTokenForPrice(
        priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    ): Token<MSRP_REVIEW_ITEM> =
        transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbMsrpReviewItemProductOptionTable) { row ->
                addEq(row.productUniversePriceToken, priceToken)
            }.uniqueResult()!!.reviewItemToken
        }

    /** The time an item was de-escalated and the ops user who did it, for a currently de-escalated item. */
    internal fun readDeEscalationStamp(
        itemToken: Token<MSRP_REVIEW_ITEM>,
    ): Pair<DateTime, Token<USER>> =
        transactor.callPrimaryReadOnly { session ->
            val dbItem = MsrpReviewItemQueries.findByToken(session, itemToken)
            dbItem.deEscalatedAt!! to dbItem.deEscalatedByUserToken!!
        }

    /** The initial-review-required item tokens for an audit, in creation order. */
    internal fun findRequiredReviewItemTokens(
        auditToken: Token<MSRP_REVIEW_AUDIT>,
    ): List<Token<MSRP_REVIEW_ITEM>> =
        transactor.callPrimaryReadOnly { session ->
            MsrpReviewItemQueries.findItemTokensByAudit(session, auditToken, selectRequiredReviewsOnly = true)
        }

    internal fun startOfDay(): DateTime = clock.currentDateTime().withTimeAtStartOfDay()

    internal fun noMatchDecision(itemToken: Token<MSRP_REVIEW_ITEM>): MsrpReviewItem =
        MsrpReviewItem(token = itemToken.id, noMatchReason = INITIAL_NO_MATCH_REASON.toNoMatchReason())

    internal fun noPriceDecision(itemToken: Token<MSRP_REVIEW_ITEM>): MsrpReviewItem =
        MsrpReviewItem(token = itemToken.id, noPriceReason = INITIAL_NO_PRICE_REASON.toNoPriceReason())

    internal fun priceDecision(itemToken: Token<MSRP_REVIEW_ITEM>): MsrpReviewItem =
        MsrpReviewItem(
            token = itemToken.id,
            observedPrice = FaireMoney(amountCents = INITIAL_OBSERVED_PRICE_MINOR, currency = INITIAL_OBSERVED_CURRENCY),
            observedCaseSize = INITIAL_OBSERVED_CASE_SIZE,
        )

    internal fun mismatchPriceDecision(itemToken: Token<MSRP_REVIEW_ITEM>): MsrpReviewItem =
        MsrpReviewItem(
            token = itemToken.id,
            observedPrice = FaireMoney(amountCents = MISMATCH_OBSERVED_PRICE_MINOR, currency = INITIAL_OBSERVED_CURRENCY),
            observedCaseSize = INITIAL_OBSERVED_CASE_SIZE,
        )

    internal fun escalatedInitialDecision(itemToken: Token<MSRP_REVIEW_ITEM>): MsrpReviewItem =
        MsrpReviewItem(
            token = itemToken.id,
            noMatchReason = INITIAL_NO_MATCH_REASON.toNoMatchReason(),
            isEscalated = true,
            initialReviewComment = "escalating for senior initial review",
        )

    /**
     * Advances an audit out of initial review with QA sampling made deterministic. The QA sample
     * size is set to the count of items mapped to true and the sampler's shuffle is steered so those
     * exact tokens are the ones selected, leaving every item's initial-review-required state
     * untouched.
     */
    internal fun advanceWithSampling(
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        sampleDecisionByItemToken: Map<Token<MSRP_REVIEW_ITEM>, Boolean>,
    ) {
        val desiredTokens = sampleDecisionByItemToken.filterValues { it }.keys
        val previousBypassConfig = settings.get(MSRP_AUDIT_REVIEW_BYPASS_CONFIG)
        settingsMutator.writeSingleValue(
            MSRP_AUDIT_REVIEW_BYPASS_CONFIG,
            previousBypassConfig.copy(
                qaReviewFixedPolicy = MsrpQaReviewFixedBypassPolicy(
                    manualReviewSampleSize = desiredTokens.size,
                ),
            ),
        )
        enqueueDeterministicSubsetForSampling(auditToken, desiredTokens)
        try {
            runAdvancement(auditToken)
        } finally {
            settingsMutator.writeSingleValue(MSRP_AUDIT_REVIEW_BYPASS_CONFIG, previousBypassConfig)
        }
    }

    /**
     * Forces the review sampler to select exactly [desiredTokens] so fixtures get a predictable set
     * of sampled items instead of a random one. Call this before triggering the sampling, alongside
     * setting the sample size to the number of desired tokens.
     */
    private fun enqueueDeterministicSubsetForSampling(
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        desiredTokens: Set<Token<MSRP_REVIEW_ITEM>>,
    ) {
        val pool = findRequiredReviewItemTokens(auditToken)
        if (pool.size <= desiredTokens.size) return

        // The sampler picks its QA subset one item at a time. Each time, it looks at the items
        // it hasn't picked yet and uses a random number to choose one: the number is how many
        // of those remaining items to count past before grabbing one. Because the number is
        // normally random, a test can't know which items get chosen, so we compute the numbers
        // ourselves and enqueue them to make the sampler pick exactly our desired items, in
        // pool order. The number a desired item needs is how many non-desired items come before
        // it: sampleSlotIndex is how many desired items were already picked, so poolPosition
        // minus sampleSlotIndex is the count of non-desired items to step past.
        val skipDistances = pool.indices
            .filter { pool[it] in desiredTokens }
            .mapIndexed { sampleSlotIndex, poolPosition -> poolPosition - sampleSlotIndex }
        testRandoms.enqueueNextIntValues(*skipDistances.toIntArray())
    }
}
