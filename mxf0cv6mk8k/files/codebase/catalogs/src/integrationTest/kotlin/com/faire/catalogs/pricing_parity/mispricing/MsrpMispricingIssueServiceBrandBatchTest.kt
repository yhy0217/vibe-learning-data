package com.faire.catalogs.pricing_parity.mispricing

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAudit
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPriceTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.OVERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.BRAND_WEBSITE
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.RESOLVED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueCreateSkipReason
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueCreateSkipReason.BrandInWspCoolDown
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueCreateSkipReason.DuplicateIssue
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueCreateSkipReason.InvalidInitialStatus
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueCreateSkipReason.MissingCanonicalCrawlToken
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueCreateSkipReason.NoCurrentRetailPrice
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueCreateSkipReason.NonPositiveReferenceMsrp
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueCreateSkipReason.PriceNotAViolation
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssue
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueBatchIngestion
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueBatchSummary
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueService
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueValidator
import com.faire.catalogs.pricing_parity.mispricing.service.PlannedMsrpMispricingIssue
import com.faire.catalogs.products.perftest.SqlRecorder
import com.faire.catalogs.products.perftest.SqlRecorderModule
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.ReplicatedEntityWriteEnforcer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.products.PricingViolationAuditEvent
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.pricing_parity.PricingReviewState
import com.faire.proto.pricing_parity.VerificationType
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID

private const val RUN_ID = "run_1"
private const val VIOLATING_REFERENCE_MSRP_CENTS = 1000L
private const val LARGE_BATCH_PRODUCT_COUNT = 20
private const val LARGE_BATCH_CRAWLS_PER_OPTION = 100
private const val LARGE_BATCH_CHUNK_COUNT = 8
private const val EXISTING_ISSUE_QUERIES_PER_CHUNK = 3
private const val CHUNK_BOUNDARY_DISTINCT_ISSUE_COUNT = 260
private val WSP_AUDIT_AT = DateTime(2026, 9, 1, 0, 0, 0, DateTimeZone.UTC)

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpMispricingIssueServiceBrandBatchTest {

    @MiskTestModule
    private val module = MsrpBrandBatchTestModule

    @Inject
    private lateinit var sqlRecorder: SqlRecorder

    @Inject
    private lateinit var service: MsrpMispricingIssueService

    @Inject
    private lateinit var validator: MsrpMispricingIssueValidator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var brandWithProductFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var scenario: BrandWithProductTestScenario
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        scenario = testScenarioRunner.setup(brandWithProductFactory)
        productOptionToken = scenario.product.optionToken()
    }

    @Test
    fun `plan matches per-issue validation for an invalid initial status`() {
        assertPlanMatchesSequentialCreates(
            issues = listOf(issue(status = RESOLVED)),
            expected = listOf(InvalidInitialStatus(RESOLVED)),
        )
    }

    @Test
    fun `plan matches per-issue validation for a non-positive reference MSRP`() {
        assertPlanMatchesSequentialCreates(
            issues = listOf(issue(referenceMsrpCents = 0L)),
            expected = listOf(NonPositiveReferenceMsrp),
        )
    }

    @Test
    fun `plan matches per-issue validation for a brand website issue without a canonical crawl token`() {
        assertPlanMatchesSequentialCreates(
            issues = listOf(issue(canonicalCrawlToken = null)),
            expected = listOf(MissingCanonicalCrawlToken),
        )
    }

    @Test
    fun `plan matches per-issue validation for a brand in WSP cool down`() {
        saveWholesalePriceAudit()

        assertPlanMatchesSequentialCreates(
            issues = listOf(issue(), issue()),
            expected = listOf(BrandInWspCoolDown, BrandInWspCoolDown),
        )
    }

    @Test
    fun `plan matches per-issue validation for an issue that already has a row`() {
        val existing = issue()
        saveExistingRow(existing)

        assertPlanMatchesSequentialCreates(
            issues = listOf(existing),
            expected = listOf(DuplicateIssue),
        )
    }

    @Test
    fun `plan matches sequential creates for the same issue twice in one batch`() {
        val repeated = issue()

        assertPlanMatchesSequentialCreates(
            issues = listOf(repeated, repeated),
            expected = listOf(null, DuplicateIssue),
        )
    }

    @Test
    fun `plan matches per-issue validation for an issue currency without a current retail price`() {
        assertPlanMatchesSequentialCreates(
            issues = listOf(issue(currency = "EUR")),
            expected = listOf(NoCurrentRetailPrice),
        )
    }

    @Test
    fun `plan matches per-issue validation for a retail price that already conforms to the MSRP`() {
        assertPlanMatchesSequentialCreates(
            issues = listOf(issue(referenceMsrpCents = 2000L)),
            expected = listOf(PriceNotAViolation(2000L)),
        )
    }

    @Test
    fun `plan matches sequential creates for a mixed batch`() {
        val otherProductOptionToken = buildProductForBrand().optionToken()
        val existing = issue()
        saveExistingRow(existing)
        val conformingThenViolating = issue(referenceMsrpCents = 2000L)
        val repeated = issue(productOptionToken = otherProductOptionToken, status = REVIEW_REQUIRED)
        val shopifyWithoutCrawl = issue(source = SHOPIFY_INTEGRATION, canonicalCrawlToken = null)

        assertPlanMatchesSequentialCreates(
            issues = listOf(
                issue(),
                existing,
                conformingThenViolating,
                conformingThenViolating.copy(referenceMsrpCents = VIOLATING_REFERENCE_MSRP_CENTS),
                repeated,
                issue(status = RESOLVED),
                repeated,
                shopifyWithoutCrawl,
                shopifyWithoutCrawl,
                issue(currency = "EUR"),
                issue(canonicalCrawlToken = null),
            ),
            expected = listOf(
                null,
                DuplicateIssue,
                PriceNotAViolation(2000L),
                null,
                null,
                InvalidInitialStatus(RESOLVED),
                DuplicateIssue,
                null,
                null,
                NoCurrentRetailPrice,
                MissingCanonicalCrawlToken,
            ),
        )
    }

    @Test
    fun `ingestBrandBatch inserts exactly the planned creates`() {
        val existing = issue()
        saveExistingRow(existing)
        val repeated = issue()
        val issues = listOf(
            issue(),
            existing,
            repeated,
            repeated,
            issue(referenceMsrpCents = 2000L),
            issue(source = SHOPIFY_INTEGRATION, canonicalCrawlToken = null),
        )
        val plannedCreates = service.planBrandBatch(scenario.brandToken, issues)
            .filter { it.skipReason == null }
            .map { it.issue }

        val ingestion = service.ingestBrandBatch(scenario.brandToken, RUN_ID, issues)

        with(ingestion.summary) {
            assertThat(createdCount).isEqualTo(3)
            assertThat(skippedCountByReason).isEqualTo(
                mapOf("DuplicateIssue" to 2, "PriceNotAViolation" to 1),
            )
        }
        assertThat(ingestion.openIssues).isEqualTo(plannedCreates + existing)
        assertThat(fetchBrandRowKeys() - existing.rowKey()).containsExactlyInAnyOrderElementsOf(
            plannedCreates.map { it.rowKey() },
        )
    }

    @Test
    fun `ingestBrandBatch applied twice inserts nothing new and skips every issue as a duplicate`() {
        val issues = List(3) { issue() }

        val firstIngestion = service.ingestBrandBatch(scenario.brandToken, RUN_ID, issues)
        val rowsAfterFirstRun = fetchBrandRowKeys()
        val secondIngestion = service.ingestBrandBatch(scenario.brandToken, RUN_ID, issues)

        assertThat(firstIngestion).isEqualTo(
            MsrpMispricingIssueBatchIngestion(
                summary = MsrpMispricingIssueBatchSummary(createdCount = 3, skippedCountByReason = mapOf()),
                plannedIssues = issues.map { PlannedMsrpMispricingIssue(it, null) },
                openIssues = issues,
            ),
        )
        assertThat(secondIngestion).isEqualTo(
            MsrpMispricingIssueBatchIngestion(
                summary = MsrpMispricingIssueBatchSummary(
                    createdCount = 0,
                    skippedCountByReason = mapOf("DuplicateIssue" to 3),
                ),
                plannedIssues = issues.map { PlannedMsrpMispricingIssue(it, DuplicateIssue) },
                openIssues = issues,
            ),
        )
        assertThat(fetchBrandRowKeys()).containsExactlyInAnyOrderElementsOf(rowsAfterFirstRun)
    }

    @Test
    fun `ingestBrandBatch leaves out a duplicate whose existing row is no longer open`() {
        val resolved = issue()
        saveExistingRow(resolved.copy(status = RESOLVED))
        val waitingForReview = issue()
        saveExistingRow(waitingForReview.copy(status = REVIEW_REQUIRED))

        val ingestion = service.ingestBrandBatch(scenario.brandToken, RUN_ID, listOf(resolved, waitingForReview))

        assertThat(ingestion).isEqualTo(
            MsrpMispricingIssueBatchIngestion(
                summary = MsrpMispricingIssueBatchSummary(
                    createdCount = 0,
                    skippedCountByReason = mapOf("DuplicateIssue" to 2),
                ),
                plannedIssues = listOf(resolved, waitingForReview).map {
                    PlannedMsrpMispricingIssue(it, DuplicateIssue)
                },
                openIssues = listOf(waitingForReview),
            ),
        )
    }

    @Test
    fun `ingestBrandBatch skips a repeat of an issue created in an earlier chunk as a duplicate`() {
        val distinctIssues = List(CHUNK_BOUNDARY_DISTINCT_ISSUE_COUNT) { issue() }

        val summary = service.ingestBrandBatch(
            brandToken = scenario.brandToken,
            runId = RUN_ID,
            issues = distinctIssues + distinctIssues.first(),
        ).summary

        assertThat(summary).isEqualTo(
            MsrpMispricingIssueBatchSummary(
                createdCount = CHUNK_BOUNDARY_DISTINCT_ISSUE_COUNT,
                skippedCountByReason = mapOf("DuplicateIssue" to 1),
            ),
        )
        assertThat(fetchBrandRowKeys()).containsExactlyInAnyOrderElementsOf(distinctIssues.map { it.rowKey() })
    }

    @Test
    fun `ingestBrandBatch ingests a 2000-issue brand batch with a fixed number of queries per chunk`() {
        val productOptionTokens = listOf(productOptionToken) +
            List(LARGE_BATCH_PRODUCT_COUNT - 1) { buildProductForBrand().optionToken() }
        val issues = productOptionTokens.flatMap { optionToken ->
            List(LARGE_BATCH_CRAWLS_PER_OPTION) { issue(productOptionToken = optionToken) }
        }
        lateinit var summary: MsrpMispricingIssueBatchSummary

        val report = sqlRecorder.recordOnCurrentThread {
            summary = service.ingestBrandBatch(scenario.brandToken, RUN_ID, issues).summary
        }

        assertThat(issues).hasSize(2000)
        assertThat(summary.createdCount).isEqualTo(2000)
        assertThat(report.count("select product_universe_product_option_prices"))
            .isEqualTo(LARGE_BATCH_CHUNK_COUNT * EXISTING_ISSUE_QUERIES_PER_CHUNK)
        assertThat(report.count("select product_option_prices")).isEqualTo(LARGE_BATCH_CHUNK_COUNT)
        assertThat(
            report.statements
                .filter { it.statement == "insert product_universe_product_option_prices" }
                .mapToSet { it.transaction },
        ).hasSize(LARGE_BATCH_CHUNK_COUNT)
    }

    private fun assertPlanMatchesSequentialCreates(
        issues: List<MsrpMispricingIssue>,
        expected: List<MispricingIssueCreateSkipReason?>,
    ) {
        val planned = service.planBrandBatch(scenario.brandToken, issues)
        val sequential = issues.map { issue ->
            val skipReason = transactor.callPrimaryReadOnly { session -> validator.validateOnCreate(session, issue) }
            service.create(issue)
            skipReason
        }

        assertThat(planned.map { it.issue }).isEqualTo(issues)
        assertThat(planned.map { it.skipReason }).isEqualTo(expected)
        assertThat(sequential).isEqualTo(expected)
    }

    private fun issue(
        productOptionToken: Token<PRODUCT_OPTION> = this.productOptionToken,
        referenceMsrpCents: Long = VIOLATING_REFERENCE_MSRP_CENTS,
        currency: String = "USD",
        canonicalCrawlToken: String? = "cc_${UUID.randomUUID()}",
        status: ProductUniverseProductOptionPriceStatus = PENDING,
        source: ProductUniverseProductOptionPriceSource = BRAND_WEBSITE,
    ): MsrpMispricingIssue = MsrpMispricingIssue(
        brandToken = scenario.brandToken,
        productOptionToken = productOptionToken,
        productToken = scenario.productToken,
        referenceMsrpCents = referenceMsrpCents,
        currency = currency,
        pageOptionToken = null,
        canonicalCrawlToken = canonicalCrawlToken,
        capturedAt = clock.currentDateTime(),
        status = status,
        rankingScore = null,
        isEgregious = null,
        sourceUrl = null,
        sellerRelationship = null,
        source = source,
        issueType = OVERPRICED,
        sourceProductOptionName = null,
    )

    private fun MsrpMispricingIssue.rowKey(): Triple<Token<PRODUCT_OPTION>, String?, Long> =
        Triple(productOptionToken, canonicalCrawlToken, referenceMsrpCents)

    private fun fetchBrandRowKeys(): List<Triple<Token<PRODUCT_OPTION>, String?, Long?>> = transactor.callPrimaryReadOnly { session ->
        session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.brandToken, scenario.brandToken)
        }.list().map { Triple(it.productOptionToken, it.canonicalCrawlToken, it.referenceMsrp.amountCents) }
    }

    private fun saveExistingRow(issue: MsrpMispricingIssue) {
        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = issue.productOptionToken,
                productToken = issue.productToken,
                brandToken = issue.brandToken,
                referenceMsrp = FaireMoney(amountCents = issue.referenceMsrpCents, currency = issue.currency),
                source = issue.source,
                pageOptionToken = issue.pageOptionToken,
                canonicalCrawlToken = issue.canonicalCrawlToken,
                capturedAt = issue.capturedAt,
                status = issue.status,
            )
        }
    }

    private fun buildProductForBrand(): Product = productBuilderProvider.get()
        .setPricesByWholesale(10_00L)
        .setUnitMultiplier(1L)
        .build(scenario.brand)

    private fun Product.optionToken(): Token<PRODUCT_OPTION> = options.single().token!!.toToken()

    private fun saveWholesalePriceAudit() {
        val event = PricingViolationAuditEvent(
            token = Token.generate<PRICING_VIOLATION_AUDIT>(),
            version = 1L,
            brandToken = scenario.brandToken,
            documentToken = null,
            catalogVerificationCheckToken = null,
            deadlineAt = null,
            dsPartition = WSP_AUDIT_AT,
            impressionsRank = null,
            reviewState = PricingReviewState.IN_INITIAL_REVIEW,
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
            createdAt = WSP_AUDIT_AT,
            updatedAt = WSP_AUDIT_AT,
        )
        replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("MAR-470") {
            transactor.callPrimary { session ->
                val dbAudit = DbCatalogPricingViolationAudit()
                dbAudit.initialize(session, event)
                dbAudit.sync(event)
                session.save(dbAudit)
            }
        }
    }
}

private object MsrpBrandBatchTestModule : ReusableTestModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
        install(SqlRecorderModule)
    }
}
