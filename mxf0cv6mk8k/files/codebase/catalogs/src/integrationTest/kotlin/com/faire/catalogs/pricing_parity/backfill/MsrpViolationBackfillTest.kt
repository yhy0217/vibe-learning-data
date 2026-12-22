package com.faire.catalogs.pricing_parity.backfill
import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPriceTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.FaireMoney
import com.faire.scenario.TestScenarioRunner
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
import java.time.Instant

private const val CSV_FILE_NAME = "msrp_violation_backfill.csv"

@TagProductArea(ProductArea.PRICING_PARITY)
@MiskTest(startService = true)
internal class MsrpViolationBackfillTest {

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
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var scenario: BrandWithProductTestScenario

    @BeforeEach
    fun setUp() {
        scenario = testScenarioRunner.setup(testScenarioFactory)
    }

    @Test
    fun `APPEND_NEW creates new row from CSV with header`() {
        val productOptionToken = scenario.product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = scenario.product.token!!.toToken<PRODUCT>()
        val canonicalCrawl = "cc:append_new_creates"
        val sourceProductOptionName = "Source Site Name"

        val csv = buildCsv(
            header = true,
            rows = listOf(
                buildFullDataRow(
                    productOptionToken = productOptionToken,
                    productToken = productToken,
                    canonicalCrawlToken = canonicalCrawl,
                    status = ProductUniverseProductOptionPriceStatus.PENDING,
                    referenceMsrpMinor = 1000,
                    issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
                    sourceProductOptionName = sourceProductOptionName,
                ),
            ),
        )

        env.of(STAGING2) {
            uploadCsv(csv)
            backfila.runBackfill<MsrpViolationBackfill, MsrpViolationBackfill.Parameters>(
                params = MsrpViolationBackfill.Parameters(
                    csvFileName = CSV_FILE_NAME,
                    operationType = MsrpViolationBackfillOperationType.APPEND_NEW.name,
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbPrice = findByProductOptionAndCanonical(session, productOptionToken, canonicalCrawl)
            assertThat(dbPrice).isNotNull()
            assertThat(dbPrice!!.status).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
            assertThat(dbPrice.referenceMsrp).isEqualTo(FaireMoney(amountCents = 1000L, currency = "USD"))
            assertThat(dbPrice.issueType).isEqualTo(ProductUniverseProductOptionPriceIssueType.OVERPRICED)
            assertThat(dbPrice.sourceProductOptionName).isEqualTo(sourceProductOptionName)
        }
    }

    @Test
    fun `APPEND_NEW parses quoted source_url containing commas`() {
        val productOptionToken = scenario.product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = scenario.product.token!!.toToken<PRODUCT>()
        val canonicalCrawl = "cc:quoted_source_url"
        val sourceUrl = "https://example.com/p?a=1,b=2"

        val csv = buildCsv(
            header = true,
            rows = listOf(
                buildFullDataRow(
                    productOptionToken = productOptionToken,
                    productToken = productToken,
                    canonicalCrawlToken = canonicalCrawl,
                    status = ProductUniverseProductOptionPriceStatus.PENDING,
                    referenceMsrpMinor = 1000,
                    sourceUrl = "\"$sourceUrl\"",
                ),
            ),
        )

        env.of(STAGING2) {
            uploadCsv(csv)
            backfila.runBackfill<MsrpViolationBackfill, MsrpViolationBackfill.Parameters>(
                params = MsrpViolationBackfill.Parameters(
                    csvFileName = CSV_FILE_NAME,
                    operationType = MsrpViolationBackfillOperationType.APPEND_NEW.name,
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbPrice = findByProductOptionAndCanonical(session, productOptionToken, canonicalCrawl)
            assertThat(dbPrice).isNotNull()
            assertThat(dbPrice!!.sourceUrl).isEqualTo(sourceUrl)
        }
    }

    @Test
    fun `APPEND_NEW skips row when same product option and canonical crawl token already exist`() {
        val productOptionToken = scenario.product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = scenario.product.token!!.toToken<PRODUCT>()
        val canonicalCrawl = "cc:append_new_skips"

        createPricingIssue(productOptionToken, productToken, canonicalCrawl)

        val csv = buildCsv(
            header = true,
            rows = listOf(
                buildFullDataRow(
                    productOptionToken = productOptionToken,
                    productToken = productToken,
                    canonicalCrawlToken = canonicalCrawl,
                    status = ProductUniverseProductOptionPriceStatus.PENDING,
                    referenceMsrpMinor = 1000,
                ),
            ),
        )

        env.of(STAGING2) {
            uploadCsv(csv)
            backfila.runBackfill<MsrpViolationBackfill, MsrpViolationBackfill.Parameters>(
                params = MsrpViolationBackfill.Parameters(
                    csvFileName = CSV_FILE_NAME,
                    operationType = MsrpViolationBackfillOperationType.APPEND_NEW.name,
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val rows = session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
                addEq(prices.productOptionToken, productOptionToken)
                addEq(prices.canonicalCrawlToken, canonicalCrawl)
            }.list()
            assertThat(rows).hasSize(1)
            assertThat(rows.single().referenceMsrp).isEqualTo(FaireMoney(amountCents = 500L, currency = "USD"))
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `MODIFY_EXISTING dry run logs the fields that would be modified, excluding blank and identifier columns`() {
        val productOptionToken = scenario.product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = scenario.product.token!!.toToken<PRODUCT>()
        val canonicalCrawl = "cc:modify_dry_run_logs_fields"

        createPricingIssue(productOptionToken, productToken, canonicalCrawl)

        // Only the identifier columns, status, and ranking_score are populated; every other column is blank.
        val partialRow = buildPartialDataRow(
            productOptionToken = productOptionToken,
            canonicalCrawlToken = canonicalCrawl,
            status = ProductUniverseProductOptionPriceStatus.RESOLVED,
            rankingScore = 0.9,
        )
        val csv = buildCsv(header = true, rows = listOf(partialRow))

        env.of(STAGING2) {
            uploadCsv(csv)
            backfila.runBackfill<MsrpViolationBackfill, MsrpViolationBackfill.Parameters>(
                params = MsrpViolationBackfill.Parameters(
                    csvFileName = CSV_FILE_NAME,
                    operationType = MsrpViolationBackfillOperationType.MODIFY_EXISTING.name,
                ),
                dryRun = true,
            )
        }

        val logEntry = TestInfoAppender.takeLastEntryContaining {
            it.message == "MsrpViolationBackfill dry run: would update row"
        }
        assertThat(logEntry).isNotNull()
        val loggedFields = (logEntry!!.metadata["fieldsToModify"] as String).split(",")
        // Only the populated, modifiable fields are reported.
        assertThat(loggedFields).containsExactlyInAnyOrder("status", "rankingScore")
        // Identifier columns are never modified, so they are excluded.
        assertThat(loggedFields).doesNotContain("productOptionToken", "canonicalCrawlToken")

        // Dry run leaves the row untouched.
        transactor.callPrimaryReadOnly { session ->
            val dbPrice = findByProductOptionAndCanonical(session, productOptionToken, canonicalCrawl)
            assertThat(dbPrice).isNotNull()
            assertThat(dbPrice!!.status).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
            assertThat(dbPrice.rankingScore).isNull()
        }
    }

    @Test
    fun `MODIFY_EXISTING skips when row does not exist`() {
        val nonExistentProductOptionToken = "po:does_not_exist_in_db".toToken<PRODUCT_OPTION>()
        val productToken = scenario.product.token!!.toToken<PRODUCT>()
        val canonicalCrawl = "cc:modify_not_found"

        val csv = buildCsv(
            header = true,
            rows = listOf(
                buildFullDataRow(
                    productOptionToken = nonExistentProductOptionToken,
                    productToken = productToken,
                    canonicalCrawlToken = canonicalCrawl,
                    status = ProductUniverseProductOptionPriceStatus.PENDING,
                    referenceMsrpMinor = 1000,
                ),
            ),
        )

        env.of(STAGING2) {
            uploadCsv(csv)
            backfila.runBackfill<MsrpViolationBackfill, MsrpViolationBackfill.Parameters>(
                params = MsrpViolationBackfill.Parameters(
                    csvFileName = CSV_FILE_NAME,
                    operationType = MsrpViolationBackfillOperationType.MODIFY_EXISTING.name,
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbPrice = ProductUniverseProductOptionPriceQueries
                .findByProductOptionTokenAndCanonicalCrawlToken(
                    session = session,
                    productOptionToken = nonExistentProductOptionToken,
                    canonicalCrawlToken = canonicalCrawl,
                )
            assertThat(dbPrice).isNull()
        }
    }

    @Test
    fun `MODIFY_EXISTING updates only the fields supplied and leaves others untouched`() {
        val productOptionToken = scenario.product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = scenario.product.token!!.toToken<PRODUCT>()
        val canonicalCrawl = "cc:modify_partial"
        val sourceProductOptionName = "Updated Source Site Name"

        createPricingIssue(productOptionToken, productToken, canonicalCrawl)

        val partialRow = buildPartialDataRow(
            productOptionToken = productOptionToken,
            canonicalCrawlToken = canonicalCrawl,
            rankingScore = 0.75,
            status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
            issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
            sourceProductOptionName = sourceProductOptionName,
        )
        val csv = buildCsv(header = true, rows = listOf(partialRow))

        env.of(STAGING2) {
            uploadCsv(csv)
            backfila.runBackfill<MsrpViolationBackfill, MsrpViolationBackfill.Parameters>(
                params = MsrpViolationBackfill.Parameters(
                    csvFileName = CSV_FILE_NAME,
                    operationType = MsrpViolationBackfillOperationType.MODIFY_EXISTING.name,
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbPrice = findByProductOptionAndCanonical(session, productOptionToken, canonicalCrawl)
            assertThat(dbPrice).isNotNull()
            // Supplied fields are updated.
            assertThat(dbPrice!!.rankingScore).isEqualTo(0.75)
            assertThat(dbPrice.issueType).isEqualTo(ProductUniverseProductOptionPriceIssueType.UNDERPRICED)
            assertThat(dbPrice.sourceProductOptionName).isEqualTo(sourceProductOptionName)
            // Omitted fields are left untouched.
            assertThat(dbPrice.referenceMsrp).isEqualTo(FaireMoney(amountCents = 500L, currency = "USD"))
            // Status written directly — bypasses state machine restrictions.
            assertThat(dbPrice.status).isEqualTo(ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED)
        }
    }

    @Test
    fun `MODIFY_EXISTING sets statusChangedAt and firstResolvedAt when status changes to RESOLVED`() {
        val productOptionToken = scenario.product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = scenario.product.token!!.toToken<PRODUCT>()
        val canonicalCrawl = "cc:modify_resolved_timestamps"

        createPricingIssue(productOptionToken, productToken, canonicalCrawl)

        val csv = buildCsv(
            header = true,
            rows = listOf(
                buildPartialDataRow(
                    productOptionToken = productOptionToken,
                    canonicalCrawlToken = canonicalCrawl,
                    status = ProductUniverseProductOptionPriceStatus.RESOLVED,
                ),
            ),
        )

        env.of(STAGING2) {
            uploadCsv(csv)
            backfila.runBackfill<MsrpViolationBackfill, MsrpViolationBackfill.Parameters>(
                params = MsrpViolationBackfill.Parameters(
                    csvFileName = CSV_FILE_NAME,
                    operationType = MsrpViolationBackfillOperationType.MODIFY_EXISTING.name,
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbPrice = findByProductOptionAndCanonical(session, productOptionToken, canonicalCrawl)
            assertThat(dbPrice).isNotNull()
            assertThat(dbPrice!!.status).isEqualTo(ProductUniverseProductOptionPriceStatus.RESOLVED)
            assertThat(dbPrice.statusChangedAt).isNotNull()
            assertThat(dbPrice.firstResolvedAt).isNotNull()
        }
    }

    @Test
    fun `APPEND_NEW logs and skips row with missing required fields`() {
        val canonicalCrawl = "cc:missing_fields"

        // A row with empty product_token (required for APPEND_NEW)
        val badRow = "po:bad_row,,br:bad,1000,USD,BRAND_WEBSITE,,$canonicalCrawl,2024-01-01T00:00:00Z,PENDING,,,,,"
        val csv = "${MsrpViolationCsvReader.Column.entries.map { it.headerName }.joinToString(",")}\n$badRow"

        env.of(STAGING2) {
            uploadCsv(csv)
            backfila.runBackfill<MsrpViolationBackfill, MsrpViolationBackfill.Parameters>(
                params = MsrpViolationBackfill.Parameters(
                    csvFileName = CSV_FILE_NAME,
                    operationType = MsrpViolationBackfillOperationType.APPEND_NEW.name,
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val exists = ProductUniverseProductOptionPriceQueries
                .existsByProductOptionTokenAndCanonicalCrawlToken(
                    session = session,
                    productOptionToken = "po:bad_row".toToken<PRODUCT_OPTION>(),
                    canonicalCrawlToken = canonicalCrawl,
                )
            assertThat(exists).isFalse()
        }
    }

    @Test
    fun `APPEND_NEW skips row when issue_type is missing`() {
        val productOptionToken = scenario.product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = scenario.product.token!!.toToken<PRODUCT>()
        val canonicalCrawl = "cc:missing_issue_type"

        val badRow = "${productOptionToken.id},${productToken.id},${scenario.brand.token.id},1000,USD,BRAND_WEBSITE,,$canonicalCrawl,2024-01-01T00:00:00Z,PENDING,,,,,"
        val csv = "${MsrpViolationCsvReader.Column.entries.map { it.headerName }.joinToString(",")}\n$badRow"

        env.of(STAGING2) {
            uploadCsv(csv)
            backfila.runBackfill<MsrpViolationBackfill, MsrpViolationBackfill.Parameters>(
                params = MsrpViolationBackfill.Parameters(
                    csvFileName = CSV_FILE_NAME,
                    operationType = MsrpViolationBackfillOperationType.APPEND_NEW.name,
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val exists = ProductUniverseProductOptionPriceQueries
                .existsByProductOptionTokenAndCanonicalCrawlToken(
                    session = session,
                    productOptionToken = productOptionToken,
                    canonicalCrawlToken = canonicalCrawl,
                )
            assertThat(exists).isFalse()
        }
    }

    @Test
    fun `CSV with wrong header fails fast`() {
        // First column matches to trigger header detection, but overall columns are wrong order/count
        val wrongHeader = "product_option_token,wrong_col_2,brand_token"
        val csv = "$wrongHeader\nsome,data,here"

        env.of(STAGING2) {
            uploadCsv(csv)
            assertThatThrownBy {
                backfila.runBackfill<MsrpViolationBackfill, MsrpViolationBackfill.Parameters>(
                    params = MsrpViolationBackfill.Parameters(
                        csvFileName = CSV_FILE_NAME,
                        operationType = MsrpViolationBackfillOperationType.APPEND_NEW.name,
                    ),
                )
            }.isInstanceOf(IllegalArgumentException::class.java)
        }
    }

    @Test
    fun `dry run makes no DB changes`() {
        val productOptionToken = scenario.product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val productToken = scenario.product.token!!.toToken<PRODUCT>()
        val canonicalCrawl = "cc:dry_run"

        val csv = buildCsv(
            header = true,
            rows = listOf(
                buildFullDataRow(
                    productOptionToken = productOptionToken,
                    productToken = productToken,
                    canonicalCrawlToken = canonicalCrawl,
                    status = ProductUniverseProductOptionPriceStatus.PENDING,
                    referenceMsrpMinor = 1000,
                ),
            ),
        )

        env.of(STAGING2) {
            uploadCsv(csv)
            backfila.runBackfill<MsrpViolationBackfill, MsrpViolationBackfill.Parameters>(
                params = MsrpViolationBackfill.Parameters(
                    csvFileName = CSV_FILE_NAME,
                    operationType = MsrpViolationBackfillOperationType.APPEND_NEW.name,
                ),
                dryRun = true,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val exists = ProductUniverseProductOptionPriceQueries
                .existsByProductOptionTokenAndCanonicalCrawlToken(
                    session = session,
                    productOptionToken = productOptionToken,
                    canonicalCrawlToken = canonicalCrawl,
                )
            assertThat(exists).isFalse()
        }
    }

    private fun createPricingIssue(
        productOptionToken: Token<PRODUCT_OPTION>,
        productToken: Token<PRODUCT>,
        canonicalCrawlToken: String,
        status: ProductUniverseProductOptionPriceStatus = ProductUniverseProductOptionPriceStatus.PENDING,
        rankingScore: Double? = null,
    ) {
        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = scenario.brand.token,
                referenceMsrp = FaireMoney(amountCents = 500L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = canonicalCrawlToken,
                capturedAt = clock.currentDateTime(),
                status = status,
                rankingScore = rankingScore,
            )
        }
    }

    private fun uploadCsv(content: String) {
        s3Client.put(
            bucketName = S3Buckets.getTempEngineeringBucket(env),
            fileName = CSV_FILE_NAME,
            content = content,
        )
    }

    private fun findByProductOptionAndCanonical(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
        canonicalCrawlToken: String,
    ): DbCatalogProductUniverseProductOptionPrice? {
        return session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { table ->
            addEq(table.productOptionToken, productOptionToken)
            addEq(table.canonicalCrawlToken, canonicalCrawlToken)
        }.uniqueResult()
    }

    private fun buildCsv(header: Boolean, rows: List<String>): String {
        val lines = mutableListOf<String>()
        if (header) {
            lines.add(MsrpViolationCsvReader.Column.entries.map { it.headerName }.joinToString(","))
        }
        lines.addAll(rows)
        return lines.joinToString("\n")
    }

    private fun buildFullDataRow(
        productOptionToken: Token<PRODUCT_OPTION>,
        productToken: Token<PRODUCT>,
        canonicalCrawlToken: String,
        status: ProductUniverseProductOptionPriceStatus,
        referenceMsrpMinor: Long,
        rankingScore: Double? = null,
        isEgregious: Boolean? = null,
        pageOptionToken: String? = null,
        sourceUrl: String? = null,
        issueType: ProductUniverseProductOptionPriceIssueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
        sourceProductOptionName: String? = null,
    ): String {
        return listOf(
            productOptionToken.id,
            productToken.id,
            scenario.brand.token.id,
            referenceMsrpMinor.toString(),
            "USD",
            ProductUniverseProductOptionPriceSource.BRAND_WEBSITE.name,
            pageOptionToken ?: "",
            canonicalCrawlToken,
            "2024-01-01T00:00:00Z",
            status.name,
            rankingScore?.toString() ?: "",
            isEgregious?.toString() ?: "",
            sourceUrl ?: "",
            issueType.name,
            sourceProductOptionName ?: "",
        ).joinToString(",")
    }

    /**
     * Builds a CSV data row that populates only the supplied fields, leaving every other column
     * blank — the shape a `MODIFY_EXISTING` backfill uses to change a subset of fields. Only the
     * identifier columns are required; the rest default to absent.
     */
    private fun buildPartialDataRow(
        productOptionToken: Token<PRODUCT_OPTION>,
        canonicalCrawlToken: String,
        productToken: Token<PRODUCT>? = null,
        brandToken: Token<BRAND>? = null,
        source: ProductUniverseProductOptionPriceSource? = null,
        capturedAt: DateTime? = null,
        status: ProductUniverseProductOptionPriceStatus? = null,
        referenceMsrpMinor: Long? = null,
        rankingScore: Double? = null,
        isEgregious: Boolean? = null,
        pageOptionToken: String? = null,
        sourceUrl: String? = null,
        issueType: ProductUniverseProductOptionPriceIssueType? = null,
        sourceProductOptionName: String? = null,
    ): String {
        return listOf(
            productOptionToken.id,
            productToken?.id ?: "",
            brandToken?.id ?: "",
            referenceMsrpMinor?.toString() ?: "",
            // A reference MSRP is only parsed when both amount and currency are present.
            if (referenceMsrpMinor != null) "USD" else "",
            source?.name ?: "",
            pageOptionToken ?: "",
            canonicalCrawlToken,
            capturedAt?.let { Instant.ofEpochMilli(it.millis).toString() } ?: "",
            status?.name ?: "",
            rankingScore?.toString() ?: "",
            isEgregious?.toString() ?: "",
            sourceUrl ?: "",
            issueType?.name ?: "",
            sourceProductOptionName ?: "",
        ).joinToString(",")
    }
}
