package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.brands.BrandEvent
import com.faire.catalogs.persistence.pricing_parity.MsrpReviewAuditTestHelper
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOption
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemTable
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
class MsrpReviewItemTestHelper @Inject internal constructor(
    private val auditTestHelper: MsrpReviewAuditTestHelper,
    private val clock: TestClock,
    private val itemFactory: DbMsrpReviewItem.Factory,
    private val itemProductOptionFactory: DbMsrpReviewItemProductOption.Factory,
    private val priceTestHelper: ProductUniverseProductOptionPriceTestHelper,
    private val productBuilderProvider: Provider<ProductBuilder>,
    private val transactor: Transactor,
) {
    /**
     * Seeds an IN_INITIAL_REVIEW audit with [count] unassigned items. Every item is given a product
     * option backed by a universe price carrying
     * [ProductUniverseProductOptionPriceTestHelper.FAKE_SOURCE_URL] and
     * [ProductUniverseProductOptionPriceTestHelper.FAKE_SOURCE_PRODUCT_OPTION_NAME], so callers can
     * assert both flow through to review responses.
     */
    fun seedAuditWithUnassignedItems(
        brand: BrandEvent,
        count: Int,
        paused: Boolean = false,
    ): Token<MSRP_REVIEW_AUDIT> {
        val auditToken = auditTestHelper.createAudit(
            brandToken = brand.token,
            state = MsrpReviewAuditState.IN_INITIAL_REVIEW,
            isPaused = paused,
        )
        val pricedOptions = List(count) { createPricedOption(brand) }
        transactor.callPrimary { session ->
            for (pricedOption in pricedOptions) {
                val dbItem = itemFactory.create(session = session, auditToken = auditToken)
                attachPricedOption(session, dbItem.token, pricedOption)
            }
        }
        return auditToken
    }

    /**
     * Seeds an IN_SECONDARY_REVIEW audit with items that have `qaReviewRequired = true` and initial
     * review already completed, making them eligible for QA assignment. Every item is given a product
     * option backed by a universe price carrying
     * [ProductUniverseProductOptionPriceTestHelper.FAKE_SOURCE_URL] and
     * [ProductUniverseProductOptionPriceTestHelper.FAKE_SOURCE_PRODUCT_OPTION_NAME].
     */
    fun seedSecondaryReviewAuditWithQaRequiredItems(
        brand: BrandEvent,
        count: Int,
        paused: Boolean = false,
    ): Token<MSRP_REVIEW_AUDIT> {
        val auditToken = auditTestHelper.createAudit(
            brandToken = brand.token,
            state = MsrpReviewAuditState.IN_SECONDARY_REVIEW,
            isPaused = paused,
        )
        val pricedOptions = List(count) { createPricedOption(brand) }
        transactor.callPrimary { session ->
            val now = clock.currentDateTime()
            for (pricedOption in pricedOptions) {
                val dbItem = itemFactory.create(session = session, auditToken = auditToken)
                dbItem.qaReviewRequired = true
                dbItem.initialReviewCompletedAt = now.minusMinutes(10)
                attachPricedOption(session, dbItem.token, pricedOption)
            }
        }
        return auditToken
    }

    fun stampAssignmentOnFirstN(
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        reviewerToken: Token<USER>,
        assignedAt: DateTime,
        count: Int,
    ): List<Token<MSRP_REVIEW_ITEM>> {
        return transactor.callPrimary { session ->
            val dbItems = session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
                addEq(items.auditToken, auditToken)
                addIsNull(items.initialReviewerToken)
            }
                .maxResults(count)
                .list()
            for (dbItem in dbItems) {
                dbItem.initialReviewerToken = reviewerToken
                dbItem.initialReviewAssignedAt = assignedAt
            }
            dbItems.map { it.token }
        }
    }

    /**
     * Stamps QA assignment on the first [count] unassigned QA-required items in the given audit.
     */
    fun stampQaAssignmentOnFirstN(
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        reviewerToken: Token<USER>,
        assignedAt: DateTime,
        count: Int,
    ): List<Token<MSRP_REVIEW_ITEM>> {
        return transactor.callPrimary { session ->
            val dbItems = session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
                addEq(items.auditToken, auditToken)
                addEq(items.qaReviewRequired, true)
                addIsNull(items.qaReviewerToken)
            }
                .maxResults(count)
                .list()
            for (dbItem in dbItems) {
                dbItem.qaReviewerToken = reviewerToken
                dbItem.qaReviewAssignedAt = assignedAt
            }
            dbItems.map { it.token }
        }
    }

    fun seedCompletedReviewsFor(
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        reviewerToken: Token<USER>,
        completedAt: DateTime,
        count: Int,
        brand: BrandEvent,
    ) {
        val pricedOptions = List(count) { createPricedOption(brand) }
        transactor.callPrimary { session ->
            for (pricedOption in pricedOptions) {
                val dbItem = itemFactory.create(session = session, auditToken = auditToken)
                dbItem.initialReviewerToken = reviewerToken
                dbItem.initialReviewAssignedAt = completedAt.minusMinutes(5)
                dbItem.initialReviewCompletedAt = completedAt
                attachPricedOption(session, dbItem.token, pricedOption)
            }
        }
    }

    /** Seeds completed QA reviews for the given reviewer in the given audit. */
    fun seedCompletedQaReviewsFor(
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        reviewerToken: Token<USER>,
        completedAt: DateTime,
        count: Int,
        brand: BrandEvent,
    ) {
        val pricedOptions = List(count) { createPricedOption(brand) }
        transactor.callPrimary { session ->
            val now = completedAt.minusMinutes(5)
            for (pricedOption in pricedOptions) {
                val dbItem = itemFactory.create(session = session, auditToken = auditToken)
                dbItem.qaReviewRequired = true
                dbItem.qaReviewerToken = reviewerToken
                dbItem.qaReviewAssignedAt = now
                dbItem.qaReviewCompletedAt = completedAt
                attachPricedOption(session, dbItem.token, pricedOption)
            }
        }
    }

    /**
     * Sets [source] on the universe-price rows backing [itemToken]'s product options.
     */
    fun setItemPriceSource(
        itemToken: Token<MSRP_REVIEW_ITEM>,
        source: ProductUniverseProductOptionPriceSource,
    ) {
        val priceTokens = transactor.callPrimaryReadOnly { session ->
            MsrpReviewItemQueries.fetchProductOptionsByTokens(session, setOf(itemToken))
                .getValue(itemToken)
                .map { it.productUniversePriceToken }
        }
        priceTestHelper.setSource(priceTokens = priceTokens, source = source)
    }

    /**
     * Builds a real product and option under [brand] and seeds the universe price that backs it,
     * carrying [ProductUniverseProductOptionPriceTestHelper.FAKE_SOURCE_URL] and
     * [ProductUniverseProductOptionPriceTestHelper.FAKE_SOURCE_PRODUCT_OPTION_NAME]. The product
     * lives above the persistence layer, so it is created here via the product builder rather than
     * expected from the caller.
     */
    private fun createPricedOption(brand: BrandEvent): SeededPricedOption {
        val product = productBuilderProvider.get().build(brand.token)
        val productOptionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productUniversePriceToken = createProductUniversePrice(
            brandToken = brand.token,
            productToken = product.token!!.toToken(),
            productOptionToken = productOptionToken,
        )
        return SeededPricedOption(productOptionToken, productUniversePriceToken)
    }

    private fun createProductUniversePrice(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        referenceMsrp: FaireMoney = FaireMoney(amountCents = 1_000L, currency = "USD"),
    ): Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE> {
        return priceTestHelper.createPricingIssueTokens(
            brandToken = brandToken,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
            productToken = productToken,
            productOptionTokens = listOf(productOptionToken),
            referenceMsrp = referenceMsrp,
            sourceUrl = ProductUniverseProductOptionPriceTestHelper.FAKE_SOURCE_URL,
            sourceProductOptionName = ProductUniverseProductOptionPriceTestHelper.FAKE_SOURCE_PRODUCT_OPTION_NAME,
        ).single()
    }

    private fun createReviewItemProductOption(
        session: WriteSession,
        reviewItemToken: Token<MSRP_REVIEW_ITEM>,
        productOptionToken: Token<PRODUCT_OPTION>,
        productUniversePriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    ) {
        itemProductOptionFactory.create(
            session = session,
            reviewItemToken = reviewItemToken,
            productOptionToken = productOptionToken,
            productUniversePriceToken = productUniversePriceToken,
        )
    }

    private fun attachPricedOption(
        session: WriteSession,
        reviewItemToken: Token<MSRP_REVIEW_ITEM>,
        pricedOption: SeededPricedOption,
    ) {
        createReviewItemProductOption(
            session = session,
            reviewItemToken = reviewItemToken,
            productOptionToken = pricedOption.productOptionToken,
            productUniversePriceToken = pricedOption.productUniversePriceToken,
        )
    }

    private data class SeededPricedOption(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val productUniversePriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    )

    companion object {
        val BRAND_MATCH_NOT_CONFIRMED_OUTCOME =
            MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_THIRD_PARTY

        const val SELLER_NAME = "Acme Resellers LLC"
        const val QA_SELLER_NAME = "Warehouse Direct"
    }
}
