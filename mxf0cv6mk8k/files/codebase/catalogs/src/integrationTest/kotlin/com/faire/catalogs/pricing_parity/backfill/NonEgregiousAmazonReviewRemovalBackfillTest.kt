package com.faire.catalogs.pricing_parity.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.MsrpReviewAuditTestHelper
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOption
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewInitialReviewBypassStatus
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoPriceReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemProductOptionQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_AUTO_REJECTED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_MANUALLY_REJECTED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_MANUALLY_VERIFIED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_SELECTED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_REJECTED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_VERIFIED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.INVALID
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.backfill.NonEgregiousAmazonReviewRemovalBackfill.Parameters
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem.BrandMatchOutcome
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

private const val CSV_FILE_NAME = "non_egregious_amazon_review_removal.csv"
private const val CSV_HEADER = "PRODUCT_OPTION_TOKEN,BRAND_TOKEN,BRAND_NAME,CONFIDENCE,IS_EGREGIOUS,PRICE_DIFF,GMV_180D"
private const val REFERENCE_MSRP_CENTS = 1000L

@TagProductArea(ProductArea.PRICING_PARITY)
@MiskTest(startService = true)
internal class NonEgregiousAmazonReviewRemovalBackfillTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var priceTestHelper: ProductUniverseProductOptionPriceTestHelper

    @Inject
    private lateinit var auditTestHelper: MsrpReviewAuditTestHelper

    @Inject
    private lateinit var itemFactory: DbMsrpReviewItem.Factory

    @Inject
    private lateinit var itemProductOptionFactory: DbMsrpReviewItemProductOption.Factory

    private val brandToken: Token<BRAND> = Token.generate()

    @Test
    fun `dry run changes nothing`() {
        val price = createPrice()
        val auditToken = createAudit()
        val itemToken = createItem(auditToken, listOf(price)) { completeReview() }

        runBackfill(buildCsv(price), dryRun = true)

        assertThat(findPriceStatus(price)).isEqualTo(REVIEW_REQUIRED)
        assertThat(findReviewStatus(price)).isEqualTo(INITIAL_REVIEW_SELECTED)
        assertThat(isQueued(price)).isTrue()
        assertThat(itemExists(itemToken)).isTrue()
        assertThat(auditExists(auditToken)).isTrue()
    }

    @Test
    fun `moves rows whose human review confirmed the brand and the reference price to PENDING`() {
        val initialReviewedPrice = createPrice()
        val qaReviewedPrice = createPrice()
        val casePackPrice = createPrice()
        val auditToken = createAudit(state = MsrpReviewAuditState.IN_SECONDARY_REVIEW)
        createItem(auditToken, listOf(initialReviewedPrice)) { completeReview() }
        createItem(auditToken, listOf(qaReviewedPrice)) {
            completeReview(brandMatchOutcome = BrandMatchOutcome.BRAND_MATCH_OUTCOME_THIRD_PARTY)
            completeReview(isQaReview = true)
        }
        createItem(auditToken, listOf(casePackPrice)) {
            completeReview(observedPriceMinor = REFERENCE_MSRP_CENTS * 3, observedCaseSize = 3L)
        }

        runBackfill(buildCsv(initialReviewedPrice, qaReviewedPrice, casePackPrice))

        for (price in listOf(initialReviewedPrice, qaReviewedPrice, casePackPrice)) {
            assertThat(findPriceStatus(price)).isEqualTo(PENDING)
            assertThat(isQueued(price)).isFalse()
        }
        assertThat(findReviewStatus(initialReviewedPrice)).isEqualTo(INITIAL_REVIEW_MANUALLY_VERIFIED)
        assertThat(findReviewStatus(qaReviewedPrice)).isEqualTo(QA_REVIEW_MANUALLY_VERIFIED)
        assertThat(findReviewStatus(casePackPrice)).isEqualTo(INITIAL_REVIEW_MANUALLY_VERIFIED)
    }

    @Test
    fun `moves every other row to INVALID`() {
        val thirdPartyPrice = createPrice()
        val sellerNotFoundPrice = createPrice()
        val correctedPrice = createPrice()
        val noMatchPrice = createPrice()
        val noPricePrice = createPrice()
        val qaThirdPartyPrice = createPrice()
        val qaCorrectedPrice = createPrice()
        val autoVerifiedPrice = createPrice()
        val autoRejectedPrice = createPrice()
        val unreviewedPrice = createPrice()
        val notQueuedPrice = createPrice()
        val auditToken = createAudit(state = MsrpReviewAuditState.IN_SECONDARY_REVIEW)
        createItem(auditToken, listOf(thirdPartyPrice)) {
            completeReview(brandMatchOutcome = BrandMatchOutcome.BRAND_MATCH_OUTCOME_THIRD_PARTY)
        }
        createItem(auditToken, listOf(sellerNotFoundPrice)) {
            completeReview(brandMatchOutcome = BrandMatchOutcome.BRAND_MATCH_OUTCOME_SELLER_NOT_FOUND)
        }
        createItem(auditToken, listOf(correctedPrice)) {
            completeReview(observedPriceMinor = REFERENCE_MSRP_CENTS + 200)
        }
        createItem(auditToken, listOf(noMatchPrice)) {
            completeReview(noMatchReason = MsrpReviewNoMatchReason.SKU, observedPriceMinor = null)
        }
        createItem(auditToken, listOf(noPricePrice)) {
            completeReview(noPriceReason = MsrpReviewNoPriceReason.PRICE_MISSING_FROM_SOURCE, observedPriceMinor = null)
        }
        createItem(auditToken, listOf(qaThirdPartyPrice)) {
            completeReview()
            completeReview(brandMatchOutcome = BrandMatchOutcome.BRAND_MATCH_OUTCOME_THIRD_PARTY, isQaReview = true)
        }
        createItem(auditToken, listOf(qaCorrectedPrice)) {
            completeReview()
            completeReview(observedPriceMinor = REFERENCE_MSRP_CENTS + 200, isQaReview = true)
        }
        createItem(auditToken, listOf(autoVerifiedPrice)) {
            initialReviewBypassStatus = MsrpReviewInitialReviewBypassStatus.AUTO_VERIFIED
        }
        createItem(auditToken, listOf(autoRejectedPrice)) {
            initialReviewBypassStatus = MsrpReviewInitialReviewBypassStatus.AUTO_REJECTED
        }
        createItem(auditToken, listOf(unreviewedPrice))
        val prices = listOf(
            thirdPartyPrice,
            sellerNotFoundPrice,
            correctedPrice,
            noMatchPrice,
            noPricePrice,
            qaThirdPartyPrice,
            qaCorrectedPrice,
            autoVerifiedPrice,
            autoRejectedPrice,
            unreviewedPrice,
            notQueuedPrice,
        )

        runBackfill(buildCsv(*prices.toTypedArray()))

        for (price in prices) {
            assertThat(findPriceStatus(price)).isEqualTo(INVALID)
            assertThat(isQueued(price)).isFalse()
        }
        for (price in listOf(thirdPartyPrice, sellerNotFoundPrice, correctedPrice, noMatchPrice, noPricePrice)) {
            assertThat(findReviewStatus(price)).isEqualTo(INITIAL_REVIEW_MANUALLY_REJECTED)
        }
        assertThat(findReviewStatus(qaThirdPartyPrice)).isEqualTo(QA_REVIEW_MANUALLY_REJECTED)
        assertThat(findReviewStatus(qaCorrectedPrice)).isEqualTo(QA_REVIEW_MANUALLY_REJECTED)
        assertThat(findReviewStatus(autoRejectedPrice)).isEqualTo(INITIAL_REVIEW_AUTO_REJECTED)
        for (price in listOf(autoVerifiedPrice, unreviewedPrice, notQueuedPrice)) {
            assertThat(findReviewStatus(price)).isEqualTo(INITIAL_REVIEW_SELECTED)
        }
    }

    @Test
    fun `removes only the backfilled option from an item that has other options`() {
        val nonEgregiousPrice = createPrice()
        val egregiousPrice = createPrice(isEgregious = true)
        val auditToken = createAudit()
        val itemToken = createItem(auditToken, listOf(nonEgregiousPrice, egregiousPrice)) { completeReview() }

        runBackfill(buildCsv(nonEgregiousPrice))

        assertThat(findPriceStatus(nonEgregiousPrice)).isEqualTo(PENDING)
        assertThat(findPriceStatus(egregiousPrice)).isEqualTo(REVIEW_REQUIRED)
        assertThat(isQueued(nonEgregiousPrice)).isFalse()
        assertThat(isQueued(egregiousPrice)).isTrue()
        assertThat(itemExists(itemToken)).isTrue()
        assertThat(auditExists(auditToken)).isTrue()
    }

    @Test
    fun `deletes an item and an audit left empty`() {
        val firstPrice = createPrice()
        val secondPrice = createPrice()
        val auditToken = createAudit(state = MsrpReviewAuditState.REVIEWS_COMPLETED)
        val itemToken = createItem(auditToken, listOf(firstPrice, secondPrice)) { completeReview() }

        runBackfill(buildCsv(firstPrice, secondPrice))

        assertThat(findPriceStatus(firstPrice)).isEqualTo(PENDING)
        assertThat(findPriceStatus(secondPrice)).isEqualTo(PENDING)
        assertThat(isQueued(firstPrice)).isFalse()
        assertThat(isQueued(secondPrice)).isFalse()
        assertThat(itemExists(itemToken)).isFalse()
        assertThat(auditExists(auditToken)).isFalse()
    }

    @Test
    fun `keeps an audit that still has egregious items and clears its escalation flag`() {
        val nonEgregiousPrice = createPrice()
        val egregiousPrice = createPrice(isEgregious = true)
        val auditToken = createAudit(hasEscalatedItems = true)
        val escalatedItemToken = createItem(auditToken, listOf(nonEgregiousPrice)) {
            escalate(clock.currentDateTime())
        }
        val egregiousItemToken = createItem(auditToken, listOf(egregiousPrice))

        runBackfill(buildCsv(nonEgregiousPrice))

        assertThat(findPriceStatus(nonEgregiousPrice)).isEqualTo(INVALID)
        assertThat(itemExists(escalatedItemToken)).isFalse()
        assertThat(itemExists(egregiousItemToken)).isTrue()
        assertThat(isQueued(egregiousPrice)).isTrue()
        val dbAudit = transactor.callPrimaryReadOnly { session ->
            MsrpReviewAuditQueries.findByTokenOrNull(session, auditToken)
        }!!
        with(dbAudit) {
            assertThat(state).isEqualTo(MsrpReviewAuditState.IN_INITIAL_REVIEW)
            assertThat(hasEscalatedItems).isFalse()
        }
    }

    @Test
    fun `leaves rows that are not Amazon, egregious, or not REVIEW_REQUIRED untouched`() {
        val brandWebsitePrice = createPrice(source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE)
        val egregiousPrice = createPrice(isEgregious = true)
        val pendingPrice = createPrice(status = PENDING)
        val auditToken = createAudit()
        createItem(auditToken, listOf(brandWebsitePrice))
        createItem(auditToken, listOf(egregiousPrice))

        runBackfill(buildCsv(brandWebsitePrice, egregiousPrice, pendingPrice))

        assertThat(findPriceStatus(brandWebsitePrice)).isEqualTo(REVIEW_REQUIRED)
        assertThat(findPriceStatus(egregiousPrice)).isEqualTo(REVIEW_REQUIRED)
        assertThat(findPriceStatus(pendingPrice)).isEqualTo(PENDING)
        assertThat(isQueued(brandWebsitePrice)).isTrue()
        assertThat(isQueued(egregiousPrice)).isTrue()
    }

    @Test
    fun `rerun does nothing`() {
        val nonEgregiousPrice = createPrice()
        val egregiousPrice = createPrice(isEgregious = true)
        val auditToken = createAudit()
        createItem(auditToken, listOf(nonEgregiousPrice))
        val egregiousItemToken = createItem(auditToken, listOf(egregiousPrice))
        val csv = buildCsv(nonEgregiousPrice)

        runBackfill(csv)
        runBackfill(csv)

        assertThat(findPriceStatus(nonEgregiousPrice)).isEqualTo(INVALID)
        assertThat(findPriceStatus(egregiousPrice)).isEqualTo(REVIEW_REQUIRED)
        assertThat(itemExists(egregiousItemToken)).isTrue()
        assertThat(auditExists(auditToken)).isTrue()
    }

    private fun DbMsrpReviewItem.completeReview(
        brandMatchOutcome: BrandMatchOutcome = BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED,
        noMatchReason: MsrpReviewNoMatchReason? = null,
        noPriceReason: MsrpReviewNoPriceReason? = null,
        observedPriceMinor: Long? = REFERENCE_MSRP_CENTS,
        observedCaseSize: Long? = 1L,
        isQaReview: Boolean = false,
    ) {
        val observedPriceCurrency = observedPriceMinor?.let { CurrencyUnit.USD }
        if (isQaReview) {
            completeQaReview(
                completedAt = clock.currentDateTime(),
                reviewerToken = Token.generate(),
                noMatchReason = noMatchReason,
                noPriceReason = noPriceReason,
                observedPriceMinor = observedPriceMinor,
                observedPriceCurrency = observedPriceCurrency,
                observedCaseSize = observedCaseSize,
                comment = null,
                brandMatchOutcome = brandMatchOutcome,
            )
        } else {
            completeInitialReview(
                completedAt = clock.currentDateTime(),
                reviewerToken = Token.generate(),
                noMatchReason = noMatchReason,
                noPriceReason = noPriceReason,
                observedPriceMinor = observedPriceMinor,
                observedPriceCurrency = observedPriceCurrency,
                observedCaseSize = observedCaseSize,
                comment = null,
                brandMatchOutcome = brandMatchOutcome,
            )
        }
    }

    private fun createPrice(
        source: ProductUniverseProductOptionPriceSource = ProductUniverseProductOptionPriceSource.AMAZON,
        isEgregious: Boolean = false,
        status: ProductUniverseProductOptionPriceStatus = REVIEW_REQUIRED,
    ): SeededPrice {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val priceToken = priceTestHelper.createPricingIssueTokens(
            brandToken = brandToken,
            capturedAt = clock.currentDateTime(),
            status = status,
            productOptionTokens = listOf(productOptionToken),
            source = source,
            isEgregious = isEgregious,
        ).single()
        transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, priceToken)
                .setReviewStatus(session, INITIAL_REVIEW_SELECTED)
        }
        return SeededPrice(productOptionToken = productOptionToken, priceToken = priceToken)
    }

    private fun createAudit(
        state: MsrpReviewAuditState = MsrpReviewAuditState.IN_INITIAL_REVIEW,
        hasEscalatedItems: Boolean = false,
    ): Token<MSRP_REVIEW_AUDIT> {
        return auditTestHelper.createAudit(
            brandToken = brandToken,
            state = state,
            hasEscalatedItems = hasEscalatedItems,
        )
    }

    private fun createItem(
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        prices: List<SeededPrice>,
        configure: DbMsrpReviewItem.() -> Unit = {},
    ): Token<MSRP_REVIEW_ITEM> {
        return transactor.callPrimary { session ->
            val dbItem = itemFactory.create(session = session, auditToken = auditToken)
            dbItem.configure()
            for (price in prices) {
                itemProductOptionFactory.create(
                    session = session,
                    reviewItemToken = dbItem.token,
                    productOptionToken = price.productOptionToken,
                    productUniversePriceToken = price.priceToken,
                )
            }
            dbItem.token
        }
    }

    private fun runBackfill(csv: String, dryRun: Boolean = false) {
        env.of(STAGING2) {
            s3Client.put(
                bucketName = S3Buckets.getTempEngineeringBucket(env),
                fileName = CSV_FILE_NAME,
                content = csv,
            )
            backfila.runBackfill<NonEgregiousAmazonReviewRemovalBackfill, Parameters>(
                params = Parameters(csvFileName = CSV_FILE_NAME),
                dryRun = dryRun,
            )
        }
    }

    private fun findPriceStatus(price: SeededPrice): ProductUniverseProductOptionPriceStatus {
        return transactor.callPrimaryReadOnly { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, price.priceToken).status
        }
    }

    private fun findReviewStatus(price: SeededPrice): ProductUniverseProductOptionPriceReviewStatus? {
        return transactor.callPrimaryReadOnly { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, price.priceToken).reviewStatus
        }
    }

    private fun isQueued(price: SeededPrice): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            MsrpReviewItemProductOptionQueries.findByProductUniversePriceToken(session, price.priceToken) != null
        }
    }

    private fun itemExists(itemToken: Token<MSRP_REVIEW_ITEM>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            MsrpReviewItemQueries.findByTokenOrNull(session, itemToken) != null
        }
    }

    private fun auditExists(auditToken: Token<MSRP_REVIEW_AUDIT>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            MsrpReviewAuditQueries.findByTokenOrNull(session, auditToken) != null
        }
    }

    private fun buildCsv(vararg prices: SeededPrice): String {
        val rows = prices.map { price ->
            listOf(
                price.productOptionToken.id,
                brandToken.id,
                "\"Petting Zoo, The\"",
                "0.97",
                "FALSE",
                "0.12",
                "1234.56",
            ).joinToString(",")
        }
        return (listOf(CSV_HEADER) + rows).joinToString("\n")
    }

    private data class SeededPrice(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    )
}
