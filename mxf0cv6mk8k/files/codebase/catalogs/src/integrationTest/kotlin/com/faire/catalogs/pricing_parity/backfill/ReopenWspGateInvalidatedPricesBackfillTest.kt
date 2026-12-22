package com.faire.catalogs.pricing_parity.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAudit
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.event.ReplicatedEntityWriteEnforcer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.products.PricingViolationAuditEvent
import com.faire.proto.pricing_parity.PricingReviewState.CATALOG_REVIEW
import com.faire.proto.pricing_parity.VerificationType
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private typealias BackfillParams = ReopenWspGateInvalidatedPricesBackfill.Params

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class ReopenWspGateInvalidatedPricesBackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var priceTestHelper: ProductUniverseProductOptionPriceTestHelper

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `dry run writes nothing`() {
        val priceToken = createInvalidatedRow(brandToken = brand.token)
        val before = findPrice(priceToken)

        runBackfill(brandTokens = listOf(brand.token), dryRun = true)

        val after = findPrice(priceToken)
        with(after) {
            assertThat(status).isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
            assertThat(reviewStatus)
                .isEqualTo(ProductUniverseProductOptionPriceReviewStatus.SKIPPED_ANOTHER_ENFORCEMENT_FLOW_ACTIVE)
            assertThat(statusChangedAt).isEqualTo(before.statusChangedAt)
        }
    }

    @Test
    fun `matching row becomes review required and clears review status`() {
        val priceToken = createInvalidatedRow(brandToken = brand.token)
        clock.advance(1, TimeUnit.HOURS)
        val expectedReopenedAt = clock.currentDateTime()

        runBackfill(brandTokens = listOf(brand.token))

        with(findPrice(priceToken)) {
            assertThat(status).isEqualTo(ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED)
            assertThat(reviewStatus).isNull()
            assertThat(statusChangedAt).isEqualTo(expectedReopenedAt)
        }
    }

    @Test
    fun `rows with another review status or brand are untouched`() {
        val otherBrand = brandBuilderProvider.get().build()
        val otherReviewStatusPrice = createInvalidatedRow(
            brandToken = brand.token,
            reviewStatus = ProductUniverseProductOptionPriceReviewStatus.SKIPPED_POST_REVIEW_COOL_OFF,
        )
        val otherBrandPrice = createInvalidatedRow(brandToken = otherBrand.token)

        runBackfill(brandTokens = listOf(brand.token))

        assertThat(findPrice(otherReviewStatusPrice).status).isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
        assertThat(findPrice(otherBrandPrice).status).isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
    }

    @Test
    fun `option with pending sibling is skipped by default and reopened when enabled`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val priceToken = createInvalidatedRow(
            brandToken = brand.token,
            productOptionToken = productOptionToken,
        )
        priceTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            productOptionTokens = listOf(productOptionToken),
        )

        runBackfill(brandTokens = listOf(brand.token))
        assertThat(findPrice(priceToken).status).isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)

        runBackfill(
            brandTokens = listOf(brand.token),
            skipOptionsWithOpenIssue = false,
        )
        with(findPrice(priceToken)) {
            assertThat(status).isEqualTo(ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED)
            assertThat(reviewStatus).isNull()
        }
    }

    @Test
    fun `brand in WSP cool down is skipped`() {
        saveRecentDirectAudit(brand.token)
        val priceToken = createInvalidatedRow(brandToken = brand.token)

        runBackfill(brandTokens = listOf(brand.token))

        with(findPrice(priceToken)) {
            assertThat(status).isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
            assertThat(reviewStatus)
                .isEqualTo(ProductUniverseProductOptionPriceReviewStatus.SKIPPED_ANOTHER_ENFORCEMENT_FLOW_ACTIVE)
        }
    }

    @Test
    fun `source and invalidation time bounds restrict matching rows`() {
        val rangeStart = DateTime.parse("2026-09-14T00:00:00Z")
        val rangeEnd = DateTime.parse("2026-09-15T00:00:00Z")

        clock.setNow(rangeStart.minusMinutes(1))
        val beforeRange = createInvalidatedRow(
            brandToken = brand.token,
            source = ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION,
        )
        clock.setNow(rangeStart)
        val matching = createInvalidatedRow(
            brandToken = brand.token,
            source = ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION,
        )
        clock.setNow(rangeStart.plusHours(1))
        val otherSource = createInvalidatedRow(
            brandToken = brand.token,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
        )
        clock.setNow(rangeEnd)
        val atExclusiveEnd = createInvalidatedRow(
            brandToken = brand.token,
            source = ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION,
        )

        runBackfill(
            brandTokens = listOf(brand.token),
            source = ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION,
            invalidatedOnOrAfter = rangeStart,
            invalidatedBefore = rangeEnd,
        )

        assertThat(findPrice(matching).status).isEqualTo(ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED)
        assertThat(findPrice(beforeRange).status).isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
        assertThat(findPrice(otherSource).status).isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
        assertThat(findPrice(atExclusiveEnd).status).isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
    }

    @Test
    fun `rerun is a no-op`() {
        val priceToken = createInvalidatedRow(brandToken = brand.token)
        runBackfill(brandTokens = listOf(brand.token))
        val reopenedAt = findPrice(priceToken).statusChangedAt
        clock.advance(1, TimeUnit.HOURS)

        runBackfill(brandTokens = listOf(brand.token))

        with(findPrice(priceToken)) {
            assertThat(status).isEqualTo(ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED)
            assertThat(statusChangedAt).isEqualTo(reopenedAt)
        }
    }

    private fun createInvalidatedRow(
        brandToken: Token<BRAND>,
        productOptionToken: Token<PRODUCT_OPTION> = Token.generate(),
        source: ProductUniverseProductOptionPriceSource = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
        reviewStatus: ProductUniverseProductOptionPriceReviewStatus =
            ProductUniverseProductOptionPriceReviewStatus.SKIPPED_ANOTHER_ENFORCEMENT_FLOW_ACTIVE,
    ): Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE> {
        val priceToken = priceTestHelper.createPricingIssueTokens(
            brandToken = brandToken,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
            productOptionTokens = listOf(productOptionToken),
            source = source,
        ).single()
        transactor.callPrimary { session ->
            val dbPrice = ProductUniverseProductOptionPriceQueries.findByToken(session, priceToken)
            dbPrice.transitionStatus(
                session = session,
                newStatus = ProductUniverseProductOptionPriceStatus.INVALID,
                clock = clock,
            )
            dbPrice.setReviewStatus(session = session, reviewStatus = reviewStatus)
        }
        return priceToken
    }

    private fun findPrice(
        priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    ): PriceState {
        return transactor.callPrimaryReadOnly { session ->
            val dbPrice = ProductUniverseProductOptionPriceQueries.findByToken(session, priceToken)
            PriceState(
                status = dbPrice.status,
                reviewStatus = dbPrice.reviewStatus,
                statusChangedAt = dbPrice.statusChangedAt,
            )
        }
    }

    private fun runBackfill(
        brandTokens: List<Token<BRAND>>,
        source: ProductUniverseProductOptionPriceSource? = null,
        invalidatedOnOrAfter: DateTime? = null,
        invalidatedBefore: DateTime? = null,
        skipOptionsWithOpenIssue: Boolean = true,
        dryRun: Boolean = false,
    ) {
        backfila.runBackfill<ReopenWspGateInvalidatedPricesBackfill, BackfillParams>(
            dryRun = dryRun,
            params = BackfillParams(
                brandTokens = brandTokens.joinToString(",") { it.id },
                source = source?.name,
                invalidatedOnOrAfter = invalidatedOnOrAfter?.toString(),
                invalidatedBefore = invalidatedBefore?.toString(),
                skipOptionsWithOpenIssue = skipOptionsWithOpenIssue,
            ),
        )
    }

    private fun saveRecentDirectAudit(brandToken: Token<BRAND>) {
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
            reviewState = CATALOG_REVIEW,
            brandOutreachSentAt = null,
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
        replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("MAR-473") {
            transactor.callPrimary { session ->
                val dbAudit = DbCatalogPricingViolationAudit()
                dbAudit.initialize(session, event)
                dbAudit.sync(event)
                session.save(dbAudit)
            }
        }
    }

    private data class PriceState(
        val status: ProductUniverseProductOptionPriceStatus,
        val reviewStatus: ProductUniverseProductOptionPriceReviewStatus?,
        val statusChangedAt: DateTime?,
    )
}
