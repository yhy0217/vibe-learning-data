package com.faire.catalogs.pricing_parity.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.deadline_extension.entities.DbBrandPricingIssueDeadlineExtension
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleMetadata
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.MsrpViolationBatchRun
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.pricing_parity.backfill.BrandPricingIssueCycleCsvBackfill.Parameters
import com.faire.catalogs.pricing_parity.backfill.BrandPricingIssueCycleCsvBackfillOperationType.CLEAR_MSRP_CYCLES
import com.faire.catalogs.pricing_parity.backfill.BrandPricingIssueCycleCsvBackfillOperationType.INSERT_CYCLES
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.USER
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import java.time.Instant

private const val CSV_FILE_NAME = "brand_pricing_issue_cycles.csv"
private const val MSRP_DAG_ID = "mq_mispricing_targeting_policy"
private val WINDOW_START = DateTime.parse("2026-08-01T00:00:00Z")
private val WINDOW_END = DateTime.parse("2026-08-08T00:00:00Z")
private val OPEN_WINDOW_START = DateTime.parse("2026-08-14T00:00:00Z")
private val OTHER_WINDOW_START = DateTime.parse("2026-07-01T00:00:00Z")
private val FIRST_INGESTION = DateTime.parse("2026-08-01T18:00:00Z")
private val LAST_INGESTION = DateTime.parse("2026-08-07T18:00:00Z")
private val FIRST_CAPTURE_AT = DateTime.parse("2026-08-01T19:00:00Z")
private val LAST_CAPTURE_AT = DateTime.parse("2026-08-07T17:00:00Z")
private val ACTION_DEADLINE_AT = DateTime.parse("2026-08-15T00:00:00Z")
private val EXTENDED_DEADLINE_AT = DateTime.parse("2026-08-29T00:00:00Z")
private val COOLDOWN_STARTS_AT = DateTime.parse("2026-08-08T00:00:00Z")
private val UPDATED_WINDOW_END = DateTime.parse("2026-08-31T00:00:00Z")
private val AUDIT = mapOf(
    "batchSeq" to "2",
    "batchStartedAt" to "2026-08-14T18:22:01Z",
    "issues" to "473",
    "pending" to "209",
    "stale" to "264",
    "closeReason" to "completed all expired",
)
private const val DEFAULT_METADATA =
    """{"batchSeq":"2","batchStartedAt":"2026-08-14T18:22:01Z","issues":"473","pending":"209","stale":"264","closeReason":"completed all expired"}"""

@TagProductArea(ProductArea.PRICING_PARITY)
@MiskTest(startService = true)
internal class BrandPricingIssueCycleCsvBackfillTest {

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
    private lateinit var cycleFactory: DbBrandPricingIssueCycle.Factory

    @Inject
    private lateinit var backfill: BrandPricingIssueCycleCsvBackfill

    @Test
    fun `INSERT_CYCLES writes a closed row with metadata and an open row`() {
        val brandToken = Token.generate<BRAND>()
        val csv = buildInsertCsv(
            closedRow(brandToken = brandToken),
            openRow(brandToken = brandToken),
        )

        env.of(STAGING2) {
            uploadCsv(csv)
            runInsert()
        }

        transactor.callPrimaryReadOnly { session ->
            val dbCycles = BrandPricingIssueCycleQueries.findByBrandToken(
                session = session,
                brandToken = brandToken,
                maxResults = 10,
            )
            assertThat(dbCycles).hasSize(2)

            val dbClosed = dbCycles.single { it.windowStart == WINDOW_START }
            with(dbClosed) {
                assertThat(program).isEqualTo(PricingProgram.MSRP_ENFORCEMENT)
                assertThat(windowEnd).isEqualTo(WINDOW_END)
                assertThat(closeReason).isEqualTo(BrandPricingIssueCycleCloseReason.INVALIDATED)
                assertThat(cooldownStartsAt).isEqualTo(COOLDOWN_STARTS_AT)
                assertThat(actionDeadlineAt).isEqualTo(ACTION_DEADLINE_AT)
                assertThat(countAsViolation).isTrue()
                assertThat(firstIngestion).isEqualTo(FIRST_INGESTION)
                assertThat(lastIngestion).isEqualTo(LAST_INGESTION)
                assertThat(firstCaptureAt).isEqualTo(FIRST_CAPTURE_AT)
                assertThat(lastCaptureAt).isEqualTo(LAST_CAPTURE_AT)
                assertThat(computedAt).isEqualTo(clock.currentDateTime())
                assertThat(metadata).isEqualTo(BrandPricingIssueCycleMetadata(audit = AUDIT))
            }

            val dbOpen = dbCycles.single { it.windowStart == OPEN_WINDOW_START }
            with(dbOpen) {
                assertThat(program).isEqualTo(PricingProgram.MSRP_ENFORCEMENT)
                assertThat(windowEnd).isNull()
                assertThat(closeReason).isNull()
                assertThat(countAsViolation).isFalse()
                assertThat(metadata).isEqualTo(BrandPricingIssueCycleMetadata(cooldownBlockExpiresAt = ACTION_DEADLINE_AT))
            }
        }
    }

    @Test
    fun `INSERT_CYCLES dry run writes nothing`() {
        val brandToken = Token.generate<BRAND>()

        env.of(STAGING2) {
            uploadCsv(buildInsertCsv(closedRow(brandToken = brandToken)))
            runInsert(dryRun = true)
        }

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                BrandPricingIssueCycleQueries.findByBrandToken(
                    session = session,
                    brandToken = brandToken,
                    maxResults = 10,
                ),
            ).isEmpty()
        }
    }

    @Test
    fun `INSERT_CYCLES skips a malformed row and still inserts the valid one`() {
        val brandToken = Token.generate<BRAND>()
        val csv = buildInsertCsv(
            ",not-a-brand,MSRP_ENFORCEMENT,2026-08-01T00:00:00Z,,,,,,,,,,",
            closedRow(brandToken = brandToken),
        )

        env.of(STAGING2) {
            uploadCsv(csv)
            runInsert()
        }

        transactor.callPrimaryReadOnly { session ->
            val dbCycles = BrandPricingIssueCycleQueries.findByBrandToken(
                session = session,
                brandToken = brandToken,
                maxResults = 10,
            )
            assertThat(dbCycles).hasSize(1)
            assertThat(dbCycles.single().windowStart).isEqualTo(WINDOW_START)
        }
    }

    @Test
    fun `INSERT_CYCLES rerun is idempotent`() {
        val brandToken = Token.generate<BRAND>()
        val csv = buildInsertCsv(closedRow(brandToken = brandToken))

        env.of(STAGING2) {
            uploadCsv(csv)
            runInsert()
            runInsert()
        }

        transactor.callPrimaryReadOnly { session ->
            val dbCycles = BrandPricingIssueCycleQueries.findByBrandToken(
                session = session,
                brandToken = brandToken,
                maxResults = 10,
            )
            assertThat(dbCycles).hasSize(1)
            assertThat(dbCycles.single().windowStart).isEqualTo(WINDOW_START)
        }
    }

    @Test
    fun `INSERT_CYCLES with the wrong header fails fast`() {
        env.of(STAGING2) {
            uploadCsv("brand_token,wrong_col\n${Token.generate<BRAND>().id},MSRP_ENFORCEMENT")
            assertThatThrownBy { runInsert() }.isInstanceOf(IllegalArgumentException::class.java)
        }
    }

    @Test
    fun `INSERT_CYCLES updates an existing cycle when the row has a token and keeps its other metadata`() {
        val brandToken = Token.generate<BRAND>()
        val existingMetadata = BrandPricingIssueCycleMetadata(
            lastScannedAt = LAST_INGESTION,
            cooldownBlockExpiresAt = ACTION_DEADLINE_AT,
            msrpViolationBatchRunsByDagId = mapOf(
                MSRP_DAG_ID to MsrpViolationBatchRun(
                    runId = "$MSRP_DAG_ID/20260807T000000",
                    runAt = LAST_INGESTION,
                    ingestedAt = LAST_INGESTION,
                    issueCount = 3,
                    createdCount = 2,
                ),
            ),
        )
        val cycleToken = createCycle(
            brandToken = brandToken,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = WINDOW_START,
            windowEnd = WINDOW_END,
            closeReason = BrandPricingIssueCycleCloseReason.NO_ACTION,
            metadata = existingMetadata,
        )

        env.of(STAGING2) {
            uploadCsv(
                buildInsertCsv(
                    closedRow(
                        brandToken = brandToken,
                        cycleToken = cycleToken,
                        windowEnd = UPDATED_WINDOW_END,
                    ),
                ),
            )
            runInsert()
        }

        transactor.callPrimaryReadOnly { session ->
            val dbCycles = BrandPricingIssueCycleQueries.findByBrandToken(
                session = session,
                brandToken = brandToken,
                maxResults = 10,
            )
            assertThat(dbCycles).hasSize(1)
            with(dbCycles.single()) {
                assertThat(token).isEqualTo(cycleToken)
                assertThat(windowEnd).isEqualTo(UPDATED_WINDOW_END)
                assertThat(closeReason).isEqualTo(BrandPricingIssueCycleCloseReason.INVALIDATED)
                assertThat(countAsViolation).isTrue()
                assertThat(metadata).isEqualTo(existingMetadata.copy(audit = AUDIT))
            }
        }
    }

    @Test
    fun `INSERT_CYCLES adopts an open cycle from its current values and only adds the deadline and cooldown block`() {
        val brandToken = Token.generate<BRAND>()
        val existingMetadata = BrandPricingIssueCycleMetadata(lastScannedAt = LAST_INGESTION, audit = AUDIT)
        val cycleToken = transactor.callPrimary { session ->
            cycleFactory.create(
                session = session,
                brandToken = brandToken,
                program = PricingProgram.WSP_ENFORCEMENT,
                windowStart = OPEN_WINDOW_START,
                computedAt = clock.currentDateTime(),
                firstIngestion = FIRST_INGESTION,
                lastIngestion = LAST_INGESTION,
                firstCaptureAt = FIRST_CAPTURE_AT,
                lastCaptureAt = LAST_CAPTURE_AT,
                countAsViolation = true,
                metadata = existingMetadata,
            ).token
        }
        val metadataJson = DEFAULT_METADATA.dropLast(1) +
            ""","cooldown_block_expires_at":"${iso(OPEN_WINDOW_START)}"}"""

        env.of(STAGING2) {
            uploadCsv(
                buildInsertCsv(
                    listOf(
                        cycleToken.id,
                        brandToken.id,
                        PricingProgram.WSP_ENFORCEMENT.name,
                        iso(OPEN_WINDOW_START),
                        "",
                        "",
                        "",
                        iso(ACTION_DEADLINE_AT),
                        "true",
                        iso(FIRST_INGESTION),
                        iso(LAST_INGESTION),
                        iso(FIRST_CAPTURE_AT),
                        iso(LAST_CAPTURE_AT),
                        metadataJson,
                    ).joinToString(","),
                ),
            )
            runInsert()
        }

        transactor.callPrimaryReadOnly { session ->
            val dbCycle = BrandPricingIssueCycleQueries.findOpenByBrandToken(session, brandToken)!!
            with(dbCycle) {
                assertThat(token).isEqualTo(cycleToken)
                assertThat(windowEnd).isNull()
                assertThat(closeReason).isNull()
                assertThat(cooldownStartsAt).isNull()
                assertThat(actionDeadlineAt).isEqualTo(ACTION_DEADLINE_AT)
                assertThat(countAsViolation).isTrue()
                assertThat(firstIngestion).isEqualTo(FIRST_INGESTION)
                assertThat(lastIngestion).isEqualTo(LAST_INGESTION)
                assertThat(firstCaptureAt).isEqualTo(FIRST_CAPTURE_AT)
                assertThat(lastCaptureAt).isEqualTo(LAST_CAPTURE_AT)
                assertThat(metadata).isEqualTo(existingMetadata.copy(cooldownBlockExpiresAt = OPEN_WINDOW_START))
            }
        }
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `CLEAR_MSRP_CYCLES deletes listed MSRP cycles from a file with a header and blank lines`() {
        val brandToken = Token.generate<BRAND>()
        val leftoverToken = createCycle(
            brandToken = brandToken,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = OTHER_WINDOW_START,
            windowEnd = WINDOW_END,
            closeReason = BrandPricingIssueCycleCloseReason.NO_ACTION,
        )
        val msrpToken = createCycle(
            brandToken = brandToken,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = WINDOW_START,
            windowEnd = WINDOW_END,
            closeReason = BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE,
        )
        val amazonToken = createCycle(
            brandToken = brandToken,
            program = PricingProgram.AMAZON_ENFORCEMENT,
            windowStart = OPEN_WINDOW_START,
            windowEnd = WINDOW_END,
            closeReason = BrandPricingIssueCycleCloseReason.NO_ACTION,
        )

        env.of(STAGING2) {
            uploadCsv(
                """
                token

                ${msrpToken.id}

                ${amazonToken.id}
                not-a-token
                """.trimIndent(),
            )
            runClear()
        }

        assertCycleTokens(brandToken, listOf(leftoverToken))
        assertThat(TestWarningAppender.takeLastMessageContaining("invalid cycle token, skipping row")).isNotNull()
    }

    @Test
    fun `CLEAR_MSRP_CYCLES refuses a WSP token in the file`() {
        val brandToken = Token.generate<BRAND>()
        val wspToken = createCycle(
            brandToken = brandToken,
            program = PricingProgram.WSP_ENFORCEMENT,
            windowStart = OTHER_WINDOW_START,
            windowEnd = WINDOW_END,
            closeReason = BrandPricingIssueCycleCloseReason.NO_ACTION,
        )
        val msrpToken = createCycle(
            brandToken = brandToken,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = WINDOW_START,
            windowEnd = WINDOW_END,
            closeReason = BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE,
        )

        env.of(STAGING2) {
            uploadCsv("${msrpToken.id}\n${wspToken.id}")
            runClear()
        }

        assertCycleTokens(brandToken, listOf(wspToken))
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `CLEAR_MSRP_CYCLES logs a warn for an unknown token`() {
        val brandToken = Token.generate<BRAND>()
        val msrpToken = createCycle(
            brandToken = brandToken,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = WINDOW_START,
            windowEnd = WINDOW_END,
            closeReason = BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE,
        )
        val unknownToken = Token.generate<BRAND_PRICING_ISSUE_CYCLE>()

        env.of(STAGING2) {
            uploadCsv("${msrpToken.id}\n${unknownToken.id}")
            runClear()
        }

        assertCycleTokens(brandToken, listOf())
        assertThat(TestWarningAppender.takeLastMessageContaining("requested cycle token not found")).isNotNull()
    }

    @Test
    fun `CLEAR_MSRP_CYCLES dry run deletes nothing`() {
        val brandToken = Token.generate<BRAND>()
        val msrpToken = createCycle(
            brandToken = brandToken,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = WINDOW_START,
            windowEnd = WINDOW_END,
            closeReason = BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE,
        )

        env.of(STAGING2) {
            uploadCsv(msrpToken.id)
            runClear(dryRun = true)
        }

        assertCycleTokens(brandToken, listOf(msrpToken))
    }

    @Test
    fun `CLEAR_MSRP_CYCLES deletes only the tokens in each batch`() {
        val brandToken = Token.generate<BRAND>()
        val firstToken = createCycle(
            brandToken = brandToken,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = WINDOW_START,
            windowEnd = WINDOW_END,
            closeReason = BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE,
        )
        val secondToken = createCycle(
            brandToken = brandToken,
            program = PricingProgram.AMAZON_ENFORCEMENT,
            windowStart = OPEN_WINDOW_START,
            windowEnd = WINDOW_END,
            closeReason = BrandPricingIssueCycleCloseReason.NO_ACTION,
        )

        env.of(STAGING2) {
            backfill.runBatch(listOf(firstToken.id), clearConfig())
            assertCycleTokens(brandToken, listOf(secondToken))

            backfill.runBatch(listOf(secondToken.id), clearConfig())
            assertCycleTokens(brandToken, listOf())
        }
    }

    @Test
    fun `INSERT_CYCLES skips a token row whose cycle has deadline extensions`() {
        val brandToken = Token.generate<BRAND>()
        val cycleToken = createCycle(
            brandToken = brandToken,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = WINDOW_START,
            windowEnd = WINDOW_END,
            closeReason = BrandPricingIssueCycleCloseReason.NO_ACTION,
            actionDeadlineAt = EXTENDED_DEADLINE_AT,
        )
        createExtension(brandToken = brandToken, cycleToken = cycleToken)

        env.of(STAGING2) {
            uploadCsv(
                buildInsertCsv(
                    closedRow(
                        brandToken = brandToken,
                        cycleToken = cycleToken,
                        windowEnd = UPDATED_WINDOW_END,
                    ),
                ),
            )
            runInsert()
        }

        transactor.callPrimaryReadOnly { session ->
            with(BrandPricingIssueCycleQueries.findByToken(session, cycleToken)) {
                assertThat(windowEnd).isEqualTo(WINDOW_END)
                assertThat(closeReason).isEqualTo(BrandPricingIssueCycleCloseReason.NO_ACTION)
                assertThat(actionDeadlineAt).isEqualTo(EXTENDED_DEADLINE_AT)
            }
        }
    }

    @Test
    fun `INSERT_CYCLES skips a token row that clears or moves the action deadline earlier`() {
        val brandToken = Token.generate<BRAND>()
        val clearedToken = createDeadlineCycle(brandToken, WINDOW_START, EXTENDED_DEADLINE_AT)
        val earlierToken = createDeadlineCycle(brandToken, OTHER_WINDOW_START, EXTENDED_DEADLINE_AT)
        val laterToken = createDeadlineCycle(brandToken, OPEN_WINDOW_START, ACTION_DEADLINE_AT)

        env.of(STAGING2) {
            uploadCsv(
                buildInsertCsv(
                    deadlineRow(brandToken, clearedToken, WINDOW_START, actionDeadlineAt = null),
                    deadlineRow(brandToken, earlierToken, OTHER_WINDOW_START, ACTION_DEADLINE_AT),
                    deadlineRow(brandToken, laterToken, OPEN_WINDOW_START, EXTENDED_DEADLINE_AT),
                ),
            )
            runInsert()
        }

        transactor.callPrimaryReadOnly { session ->
            for (skippedToken in listOf(clearedToken, earlierToken)) {
                with(BrandPricingIssueCycleQueries.findByToken(session, skippedToken)) {
                    assertThat(windowEnd).isEqualTo(WINDOW_END)
                    assertThat(closeReason).isEqualTo(BrandPricingIssueCycleCloseReason.NO_ACTION)
                    assertThat(cooldownStartsAt).isNull()
                    assertThat(actionDeadlineAt).isEqualTo(EXTENDED_DEADLINE_AT)
                    assertThat(countAsViolation).isFalse()
                    assertThat(metadata).isEqualTo(BrandPricingIssueCycleMetadata())
                }
            }
            assertFullRowApplied(
                session = session,
                cycleToken = laterToken,
                expectedDeadlineAt = EXTENDED_DEADLINE_AT,
            )
        }
    }

    @Test
    fun `INSERT_CYCLES applies a row that clears or moves the deadline earlier when allowEarlierDeadlines is set`() {
        val brandToken = Token.generate<BRAND>()
        val clearedToken = createDeadlineCycle(brandToken, WINDOW_START, EXTENDED_DEADLINE_AT)
        val earlierToken = createDeadlineCycle(brandToken, OTHER_WINDOW_START, EXTENDED_DEADLINE_AT)

        env.of(STAGING2) {
            uploadCsv(
                buildInsertCsv(
                    deadlineRow(brandToken, clearedToken, WINDOW_START, actionDeadlineAt = null),
                    deadlineRow(brandToken, earlierToken, OTHER_WINDOW_START, ACTION_DEADLINE_AT),
                ),
            )
            runInsert(allowEarlierDeadlines = true)
        }

        transactor.callPrimaryReadOnly { session ->
            assertFullRowApplied(
                session = session,
                cycleToken = clearedToken,
                expectedDeadlineAt = null,
            )
            assertFullRowApplied(
                session = session,
                cycleToken = earlierToken,
                expectedDeadlineAt = ACTION_DEADLINE_AT,
            )
        }
    }

    @Test
    fun `CLEAR_MSRP_CYCLES refuses a cycle with deadline extensions`() {
        val brandToken = Token.generate<BRAND>()
        val extendedToken = createCycle(
            brandToken = brandToken,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = WINDOW_START,
            windowEnd = WINDOW_END,
            closeReason = BrandPricingIssueCycleCloseReason.NO_ACTION,
            actionDeadlineAt = EXTENDED_DEADLINE_AT,
        )
        createExtension(brandToken = brandToken, cycleToken = extendedToken)
        val plainToken = createCycle(
            brandToken = brandToken,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = OTHER_WINDOW_START,
            windowEnd = WINDOW_END,
            closeReason = BrandPricingIssueCycleCloseReason.NO_ACTION,
        )

        env.of(STAGING2) {
            uploadCsv("${extendedToken.id}\n${plainToken.id}")
            runClear(allowClearOpenCycles = true)
        }

        assertCycleTokens(brandToken, listOf(extendedToken))
    }

    @Test
    fun `CLEAR_MSRP_CYCLES deletes an open cycle only when allowClearOpenCycles is set`() {
        val brandToken = Token.generate<BRAND>()
        val openToken = createCycle(
            brandToken = brandToken,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = OPEN_WINDOW_START,
            windowEnd = null,
            closeReason = null,
        )

        env.of(STAGING2) {
            uploadCsv(openToken.id)
            runClear()
            assertCycleTokens(brandToken, listOf(openToken))

            runClear(allowClearOpenCycles = true)
            assertCycleTokens(brandToken, listOf())
        }
    }

    private fun runInsert(dryRun: Boolean = false, allowEarlierDeadlines: Boolean = false) {
        backfila.runBackfill<BrandPricingIssueCycleCsvBackfill, Parameters>(
            params = Parameters(
                csvFileName = CSV_FILE_NAME,
                operationType = INSERT_CYCLES.name,
                allowEarlierDeadlines = allowEarlierDeadlines,
            ),
            dryRun = dryRun,
        )
    }

    private fun runClear(dryRun: Boolean = false, allowClearOpenCycles: Boolean = false) {
        backfila.runBackfill<BrandPricingIssueCycleCsvBackfill, Parameters>(
            params = Parameters(
                csvFileName = CSV_FILE_NAME,
                operationType = CLEAR_MSRP_CYCLES.name,
                allowClearOpenCycles = allowClearOpenCycles,
            ),
            dryRun = dryRun,
        )
    }

    private fun clearConfig(): BackfillConfig<Parameters> {
        return BackfillConfig(
            parameters = Parameters(
                csvFileName = CSV_FILE_NAME,
                operationType = CLEAR_MSRP_CYCLES.name,
            ),
            partitionName = "test",
            dryRun = false,
            backfillId = "test",
        )
    }

    private fun assertCycleTokens(
        brandToken: Token<BRAND>,
        expectedTokens: List<Token<BRAND_PRICING_ISSUE_CYCLE>>,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbCycles = BrandPricingIssueCycleQueries.findByBrandToken(
                session = session,
                brandToken = brandToken,
                maxResults = 10,
            )
            assertThat(dbCycles.map { it.token }).containsExactlyInAnyOrderElementsOf(expectedTokens)
        }
    }

    private fun uploadCsv(content: String) {
        s3Client.put(
            bucketName = S3Buckets.getTempEngineeringBucket(env),
            fileName = CSV_FILE_NAME,
            content = content,
        )
    }

    private fun createCycle(
        brandToken: Token<BRAND>,
        program: PricingProgram,
        windowStart: DateTime,
        windowEnd: DateTime?,
        closeReason: BrandPricingIssueCycleCloseReason?,
        metadata: BrandPricingIssueCycleMetadata? = null,
        actionDeadlineAt: DateTime? = null,
    ): Token<BRAND_PRICING_ISSUE_CYCLE> {
        return transactor.callPrimary { session ->
            val dbCycle = cycleFactory.create(
                session = session,
                brandToken = brandToken,
                program = program,
                windowStart = windowStart,
                computedAt = clock.currentDateTime(),
                windowEnd = windowEnd,
                closeReason = closeReason,
                actionDeadlineAt = actionDeadlineAt,
            )
            if (metadata != null) {
                dbCycle.metadata = metadata
                session.update(dbCycle)
            }
            dbCycle.token
        }
    }

    private fun createDeadlineCycle(
        brandToken: Token<BRAND>,
        windowStart: DateTime,
        actionDeadlineAt: DateTime,
    ): Token<BRAND_PRICING_ISSUE_CYCLE> {
        return createCycle(
            brandToken = brandToken,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = windowStart,
            windowEnd = WINDOW_END,
            closeReason = BrandPricingIssueCycleCloseReason.NO_ACTION,
            actionDeadlineAt = actionDeadlineAt,
        )
    }

    private fun deadlineRow(
        brandToken: Token<BRAND>,
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        windowStart: DateTime,
        actionDeadlineAt: DateTime?,
    ): String {
        return closedRow(
            brandToken = brandToken,
            cycleToken = cycleToken,
            windowStart = windowStart,
            windowEnd = UPDATED_WINDOW_END,
            actionDeadlineAt = actionDeadlineAt,
        )
    }

    private fun assertFullRowApplied(
        session: ReadSession,
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        expectedDeadlineAt: DateTime?,
    ) {
        with(BrandPricingIssueCycleQueries.findByToken(session, cycleToken)) {
            assertThat(windowEnd).isEqualTo(UPDATED_WINDOW_END)
            assertThat(closeReason).isEqualTo(BrandPricingIssueCycleCloseReason.INVALIDATED)
            assertThat(cooldownStartsAt).isEqualTo(COOLDOWN_STARTS_AT)
            assertThat(actionDeadlineAt).isEqualTo(expectedDeadlineAt)
            assertThat(countAsViolation).isTrue()
            assertThat(metadata).isEqualTo(BrandPricingIssueCycleMetadata(audit = AUDIT))
        }
    }

    private fun createExtension(
        brandToken: Token<BRAND>,
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
    ) {
        transactor.callPrimary { session ->
            DbBrandPricingIssueDeadlineExtension.Factory.create(
                session = session,
                brandToken = brandToken,
                cycleToken = cycleToken,
                program = PricingProgram.MSRP_ENFORCEMENT,
                previousDeadlineAt = ACTION_DEADLINE_AT,
                newDeadlineAt = EXTENDED_DEADLINE_AT,
                reason = "test extension",
                grantedByUserToken = Token.generate<USER>(),
            )
        }
    }

    private fun buildInsertCsv(vararg rows: String): String {
        val header = BrandPricingIssueCycleCsvReader.Column.entries.joinToString(",") { it.headerName }
        return (listOf(header) + rows).joinToString("\n")
    }

    private fun closedRow(
        brandToken: Token<BRAND>,
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>? = null,
        windowStart: DateTime = WINDOW_START,
        windowEnd: DateTime = WINDOW_END,
        actionDeadlineAt: DateTime? = ACTION_DEADLINE_AT,
    ): String {
        return listOf(
            cycleToken?.id.orEmpty(),
            brandToken.id,
            PricingProgram.MSRP_ENFORCEMENT.name,
            iso(windowStart),
            iso(windowEnd),
            BrandPricingIssueCycleCloseReason.INVALIDATED.name,
            iso(COOLDOWN_STARTS_AT),
            actionDeadlineAt?.let { iso(it) }.orEmpty(),
            "true",
            iso(FIRST_INGESTION),
            iso(LAST_INGESTION),
            iso(FIRST_CAPTURE_AT),
            iso(LAST_CAPTURE_AT),
            DEFAULT_METADATA,
        ).joinToString(",")
    }

    private fun openRow(brandToken: Token<BRAND>): String {
        return listOf(
            "",
            brandToken.id,
            PricingProgram.MSRP_ENFORCEMENT.name,
            iso(OPEN_WINDOW_START),
            "",
            "",
            "",
            "",
            "false",
            iso(FIRST_INGESTION),
            iso(LAST_INGESTION),
            iso(FIRST_CAPTURE_AT),
            iso(LAST_CAPTURE_AT),
            """{"cooldown_block_expires_at":"${iso(ACTION_DEADLINE_AT)}"}""",
        ).joinToString(",")
    }

    private fun iso(dateTime: DateTime): String = Instant.ofEpochMilli(dateTime.millis).toString()
}
