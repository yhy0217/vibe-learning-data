package com.faire.catalogs.pricing_parity.ingestion

import com.faire.api.isInstanceOf
import com.faire.api.isPersistenceException
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.cooldown.queries.BrandPricingIssueCooldownQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleMetadata
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.MsrpViolationBatchRun
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.entities.DbBrandMsrpViolationBatchRun
import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.entities.MsrpBatchReadFailureReason
import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.entities.MsrpBatchRunOutcome
import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.entities.MsrpBatchRunStatus
import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.queries.BrandMsrpViolationBatchRunQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPriceTable
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.ingestion.jobs.IngestMsrpViolationBrandBatchJob
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationBatchRunService
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationBrandBatchRejectReason
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationParseResult
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationSkipReason
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueService
import com.faire.catalogs.settings.MsrpViolationIngestionSettings.MSRP_VIOLATION_BRAND_BATCH_MODE
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Product
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpViolationBrandBatchMode
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonSyntaxException
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.util.UUID
import java.util.zip.GZIPOutputStream

private const val DAG_ID = "mq_mispricing_targeting_policy"
private const val RUN_ID = "$DAG_ID/20261016T000000"
private const val OLDER_RUN_ID = "$DAG_ID/20261015T000000"
private const val BRAND_TOKEN = "b_abc"
private const val S3_BUCKET = "faire-us-east-1-test-datascience"
private const val S3_PREFIX = "brand_pricing/msrp_violations/$RUN_ID/$BRAND_TOKEN/"
private const val ISSUE_COUNT = 2000
private const val VIOLATING_REFERENCE_MSRP_MINOR = 1000L
private const val CONFORMING_REFERENCE_MSRP_MINOR = 2000L
private const val BATCH_ISSUE_COUNT = 3
private const val ENFORCEMENT_BLOCK_DAYS = 14
private const val MSRP_ENFORCEMENT_COOLDOWN_DAYS = 10
private const val EXEMPTION_DAYS = 30
private val RUN_AT = DateTime.parse("2026-10-16T00:00:00Z")
private val ACTOR_USER_TOKEN = Token.generate<USER>()

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class IngestMsrpViolationBrandBatchJobHandlerTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var handler: IngestMsrpViolationBrandBatchJobHandler

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var env: Env

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var cycleFactory: DbBrandPricingIssueCycle.Factory

    @Inject
    private lateinit var cooldownService: BrandPricingIssueCooldownService

    @Inject
    private lateinit var msrpMispricingIssueService: MsrpMispricingIssueService

    @Inject
    private lateinit var batchRunService: MsrpViolationBatchRunService

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var brandWithProductFactory: BrandWithProductTestScenario.Factory

    private lateinit var scenario: BrandWithProductTestScenario
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        scenario = testScenarioRunner.setup(brandWithProductFactory)
        productOptionToken = scenario.product.optionToken()
    }

    @Test
    fun `DAG message body deserializes into the job`() {
        val body = """
            {
              "runId": "$RUN_ID",
              "brandToken": "$BRAND_TOKEN",
              "schemaVersion": 1,
              "s3Bucket": "$S3_BUCKET",
              "s3Prefix": "$S3_PREFIX",
              "issueCount": $ISSUE_COUNT
            }
        """.trimIndent()

        val job = gson.fromJson(body, IngestMsrpViolationBrandBatchJob::class.java)

        assertThat(job).isEqualTo(
            IngestMsrpViolationBrandBatchJob(
                runId = RUN_ID,
                brandToken = BRAND_TOKEN,
                schemaVersion = 1,
                s3Bucket = S3_BUCKET,
                s3Prefix = S3_PREFIX,
                issueCount = ISSUE_COUNT,
            ),
        )
    }

    @Test
    fun `mode off acknowledges the batch without reading it`() {
        uploadBatch()

        val result = handler.handle(job(issueCount = BATCH_ISSUE_COUNT + 1))

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(createdIssueCount()).isEqualTo(0)
        assertThat(cycles()).isEmpty()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `shadow mode logs the planned creates and skips without writing anything`() {
        setMode(MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_SHADOW)
        createCycle()
        val cyclesBefore = cycles()
        uploadBatch()

        val result = handler.handle(job())

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(createdIssueCount()).isEqualTo(0)
        assertThat(cycles()).isEqualTo(cyclesBefore)
        assertThat(latestRun()).isNull()
        assertNoRecordedRun()
        val processedLog = TestInfoAppender.takeLastEntryContaining { it.message == "msrp_brand_batch_processed" }
        assertThat(processedLog!!.metadata).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "runId" to RUN_ID,
                "brandToken" to scenario.brandToken.id,
                "dagId" to DAG_ID,
                "mode" to MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_SHADOW,
                "issueCount" to BATCH_ISSUE_COUNT,
                "parsedCount" to 2,
                "parseSkippedCountByReason" to mapOf(
                    MsrpViolationSkipReason.BRAND_WEBSITE_MISSING_CANONICAL_CRAWL_TOKEN to 1,
                ),
                "createdCount" to 1,
                "skippedCountByReason" to mapOf("PriceNotAViolation" to 1),
            ),
        )
        assertThat(processedLog.metadata).containsKey(CustomLogDetails.key("durationMs"))
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `on mode creates the issues, opens the brand's cycle with its block and records the run on it`() {
        setMode(MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_ON)
        uploadBatch()

        val result = handler.handle(job())

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(createdIssueCount()).isEqualTo(1)
        val blockExpiresAt = clock.currentDateTime().plusDays(ENFORCEMENT_BLOCK_DAYS)
        val openCycle = cycles().single()
        assertThat(openCycle.program).isEqualTo(MSRP_ENFORCEMENT)
        assertThat(openCycle.windowEnd).isNull()
        assertThat(openCycle.metadata).isEqualTo(
            BrandPricingIssueCycleMetadata(
                msrpViolationBatchRunsByDagId = mapOf(DAG_ID to expectedRun(createdCount = 1)),
                cooldownBlockExpiresAt = blockExpiresAt,
            ),
        )
        assertThat(cooldownExpirations()).isEqualTo(PricingProgram.entries.associateWith { blockExpiresAt })
        assertThat(latestRun()).isEqualTo(expectedRun(createdCount = 1))
        withRecordedRun {
            assertThat(cycleToken).isEqualTo(openCycle.token)
            assertThat(skippedCountByReason).isEqualTo(mapOf("PriceNotAViolation" to 1))
        }
        val processedLog = TestInfoAppender.takeLastEntryContaining { it.message == "msrp_brand_batch_processed" }
        assertThat(processedLog!!.metadata).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "mode" to MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_ON,
                "createdCount" to 1,
                "skippedCountByReason" to mapOf("PriceNotAViolation" to 1),
                "cycleToken" to openCycle.token.id,
            ),
        )
    }

    @Test
    fun `on mode creates the issues and records the run but leaves cycles untouched while a cycle is open`() {
        setMode(MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_ON)
        createCycle()
        val cyclesBefore = cycles()
        uploadBatch()

        val result = handler.handle(job())

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(createdIssueCount()).isEqualTo(1)
        assertThat(cycles()).isEqualTo(cyclesBefore)
        assertThat(latestRun()).isEqualTo(expectedRun(createdCount = 1))
    }

    @Test
    fun `on mode creates the issues and records the run but leaves cycles untouched while the brand is in cooldown`() {
        setMode(MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_ON)
        createCooldownCycle()
        val cyclesBefore = cycles()
        uploadBatch()

        val result = handler.handle(job())

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(createdIssueCount()).isEqualTo(1)
        assertThat(cycles()).isEqualTo(cyclesBefore)
        assertThat(latestRun()).isEqualTo(expectedRun(createdCount = 1))
    }

    @Test
    fun `on mode skips an older run delivered after a newer run that opened no cycle`() {
        setMode(MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_ON)
        createCooldownCycle()
        uploadBatch()
        assertThat(handler.handle(job())).isEqualTo(JobRun.done())
        uploadBatch(prefix = prefix(OLDER_RUN_ID))

        val olderResult = handler.handle(job(runId = OLDER_RUN_ID))

        assertThat(olderResult).isEqualTo(
            JobRun.skip("MSRP violation brand batch $OLDER_RUN_ID is not newer than $RUN_ID"),
        )
        withRecordedRun(OLDER_RUN_ID) {
            assertThat(skippedCountByReason).isEqualTo(mapOf("NotNewerThanLatestRun" to BATCH_ISSUE_COUNT))
        }
        assertThat(createdIssueCount()).isEqualTo(1)
        assertThat(latestRun()).isEqualTo(expectedRun(createdCount = 1))
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `on mode skips a blocked brand's issues and opens no cycle`() {
        setMode(MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_ON)
        cooldownService.setExemption(
            brandToken = scenario.brandToken,
            programs = setOf(MSRP_ENFORCEMENT),
            expiresAt = clock.currentDateTime().plusDays(EXEMPTION_DAYS),
            actorUserToken = ACTOR_USER_TOKEN,
            reason = "Partnerships pilot brand",
        )
        uploadBatch()

        val result = handler.handle(job())

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(createdIssueCount()).isEqualTo(0)
        assertThat(cycles()).isEmpty()
        assertThat(latestRun()).isEqualTo(expectedRun(createdCount = 0))
        withRecordedRun {
            assertThat(status).isEqualTo(MsrpBatchRunStatus.PROCESSED)
            assertThat(skippedCountByReason).isEqualTo(mapOf("BrandProgramBlocked" to 2))
            assertThat(parseSkippedCountByReason).isEqualTo(mapOf("BRAND_WEBSITE_MISSING_CANONICAL_CRAWL_TOKEN" to 1))
            assertThat(cycleToken).isNull()
        }
        val processedLog = TestInfoAppender.takeLastEntryContaining { it.message == "msrp_brand_batch_processed" }
        assertThat(processedLog!!.metadata).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "createdCount" to 0,
                "skippedCountByReason" to mapOf("BrandProgramBlocked" to 2),
            ),
        )
    }

    @Test
    fun `on mode opens the cycle for a redelivered batch whose rows an earlier attempt already created`() {
        setMode(MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_ON)
        val violatingCrawlToken = "cc_${UUID.randomUUID()}"
        val earlierAttemptIssue = MsrpViolationEventParser.parse(
            JsonParser.parseString(violationLine(VIOLATING_REFERENCE_MSRP_MINOR, violatingCrawlToken)).asJsonObject,
        ) as MsrpViolationParseResult.Parsed
        assertThat(msrpMispricingIssueService.create(earlierAttemptIssue.violation)).isNotNull()
        uploadBatch(violatingCrawlToken = violatingCrawlToken)

        val result = handler.handle(job())

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(createdIssueCount()).isEqualTo(1)
        val openCycle = cycles().single()
        assertThat(openCycle.windowEnd).isNull()
        assertThat(openCycle.metadata.msrpViolationBatchRunsByDagId)
            .isEqualTo(mapOf(DAG_ID to expectedRun(createdCount = 0)))
        assertThat(latestRun()).isEqualTo(expectedRun(createdCount = 0))
    }

    @Test
    fun `malformed JSON remains the primary error when the run ID is too long to persist`() {
        setMode(MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_ON)
        val batchJob = job(runId = RUN_ID.padStart(256, 'a'))
        s3Client.put(batchJob.s3Bucket, "${batchJob.s3Prefix}part-00000.jsonl.gz", gzip("""{"name":"broken"quote"}"""))

        assertThatThrownBy { handler.handle(batchJob) }
            .isInstanceOf<JsonSyntaxException>()
            .satisfies { error -> assertThat(error.suppressed.single()).isPersistenceException() }
    }

    @Test
    fun `malformed JSON records a read failure and a corrected delivery updates that same row`() {
        setMode(MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_ON)
        s3Client.put(S3Buckets.getDataScienceBucket(env), "${prefix()}part-00000.jsonl.gz", gzip("""{"name":"broken"quote"}"""))

        assertThatThrownBy { handler.handle(job()) }.isInstanceOf<JsonSyntaxException>()

        assertThat(latestRun()).isNull()
        val failedId = withRecordedRun {
            assertThat(status).isEqualTo(MsrpBatchRunStatus.READ_FAILED)
            assertThat(readFailureReason).isEqualTo(MsrpBatchReadFailureReason.MALFORMED_JSON)
            assertThat(issueCount).isEqualTo(BATCH_ISSUE_COUNT)
            assertThat(createdCount).isEqualTo(0)
            assertThat(cycleToken).isNull()
            id
        }

        uploadBatch()
        assertThat(handler.handle(job())).isEqualTo(JobRun.done())

        assertThat(latestRun()).isEqualTo(expectedRun(createdCount = 1))
        val openedCycle = cycles().single()
        withRecordedRun {
            assertThat(id).isEqualTo(failedId)
            assertThat(status).isEqualTo(MsrpBatchRunStatus.PROCESSED)
            assertThat(readFailureReason).isNull()
            assertThat(cycleToken).isEqualTo(openedCycle.token)
            assertThat(skippedCountByReason).isEqualTo(mapOf("PriceNotAViolation" to 1))
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `skips a repeated run and an older run without reading them`() {
        setMode(MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_ON)
        val failedRun = expectedRun(createdCount = 0).copy(runId = OLDER_RUN_ID, runAt = RUN_AT.minusDays(1))
        batchRunService.record(
            scenario.brandToken,
            DAG_ID,
            failedRun,
            MsrpBatchRunOutcome.ReadFailed(MsrpBatchReadFailureReason.MALFORMED_JSON),
        )
        batchRunService.record(
            scenario.brandToken,
            DAG_ID,
            expectedRun(createdCount = 1),
            MsrpBatchRunOutcome.Processed(mapOf(), mapOf(), cycleToken = null),
        )

        val repeatedResult = handler.handle(job())
        val olderResult = handler.handle(job(runId = OLDER_RUN_ID))

        assertThat(repeatedResult).isEqualTo(
            JobRun.skip("MSRP violation brand batch $RUN_ID is not newer than $RUN_ID"),
        )
        assertThat(olderResult).isEqualTo(
            JobRun.skip("MSRP violation brand batch $OLDER_RUN_ID is not newer than $RUN_ID"),
        )
        withRecordedRun(OLDER_RUN_ID) {
            assertThat(readFailureReason).isEqualTo(MsrpBatchReadFailureReason.MALFORMED_JSON)
            assertThat(status).isEqualTo(MsrpBatchRunStatus.READ_FAILED)
        }
        assertThat(createdIssueCount()).isEqualTo(0)
        assertThat(cycles()).isEmpty()
        val skippedLog = TestInfoAppender.takeLastEntryContaining { it.message == "msrp_brand_batch_already_processed" }
        assertThat(skippedLog!!.metadata).containsAllEntriesOf(
            CustomLogDetails.metadata("runId" to OLDER_RUN_ID, "latestRunId" to RUN_ID),
        )
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `rejects a bucket other than the data science bucket`() {
        setMode(MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_SHADOW)
        val otherBucket = S3Buckets.getTempEngineeringBucket(env)
        uploadBatch(bucket = otherBucket)

        val result = handler.handle(job(s3Bucket = otherBucket))

        assertThat(result).isEqualTo(JobRun.skip("Rejected MSRP violation brand batch: UNEXPECTED_BUCKET"))
        assertThat(TestWarningAppender.takeLastMessageContaining("msrp_brand_batch_rejected")).isNotNull()
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `rejects a prefix outside the brand's MSRP violations folder for the run`() {
        setMode(MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_SHADOW)
        val otherPrefix = "brand_pricing/other/$RUN_ID/${scenario.brandToken.id}/"
        uploadBatch(prefix = otherPrefix)

        val result = handler.handle(job(s3Prefix = otherPrefix))

        assertThat(result).isEqualTo(JobRun.skip("Rejected MSRP violation brand batch: UNEXPECTED_PREFIX"))
        assertThat(TestWarningAppender.takeLastMessageContaining("msrp_brand_batch_rejected")).isNotNull()
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `rejects a batch with rows for another brand`() {
        setMode(MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_ON)
        uploadBatch(lastRowBrandToken = Token.generate<BRAND>())

        val result = handler.handle(job())

        assertThat(result).isEqualTo(
            JobRun.skip("MSRP violation brand batch ${prefix()} has issues for other brands"),
        )
        withRecordedRun {
            assertThat(readFailureReason).isEqualTo(MsrpBatchReadFailureReason.ISSUES_FOR_OTHER_BRANDS)
        }
        val rejectedLog = TestWarningAppender.takeLastEntryContaining { it.message == "msrp_brand_batch_rejected" }
        assertThat(rejectedLog!!.metadata).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "reason" to MsrpViolationBrandBatchRejectReason.ISSUES_FOR_OTHER_BRANDS,
                "foreignBrandCount" to 1,
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `retries when the rows read do not match the issue count`() {
        setMode(MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_ON)
        uploadBatch()

        val result = handler.handle(job(issueCount = BATCH_ISSUE_COUNT + 1))

        assertThat(result.retry).isTrue()
        withRecordedRun {
            assertThat(readFailureReason).isEqualTo(MsrpBatchReadFailureReason.ROW_COUNT_MISMATCH)
        }
        assertThat(TestWarningAppender.takeLastMessageContaining("msrp_brand_batch_row_count_mismatch")).isNotNull()
    }

    @Test
    fun `shadow mode never records read failures`() {
        setMode(MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_SHADOW)
        uploadBatch()

        assertThat(handler.handle(job(issueCount = BATCH_ISSUE_COUNT + 1)).retry).isTrue()
        assertNoRecordedRun()
    }

    private fun setMode(mode: MsrpViolationBrandBatchMode) {
        settingsMutator.writeSingleValue(MSRP_VIOLATION_BRAND_BATCH_MODE, mode)
    }

    private fun job(
        runId: String = RUN_ID,
        issueCount: Int = BATCH_ISSUE_COUNT,
        s3Bucket: String = S3Buckets.getDataScienceBucket(env),
        s3Prefix: String = prefix(runId),
    ): IngestMsrpViolationBrandBatchJob = IngestMsrpViolationBrandBatchJob(
        runId = runId,
        brandToken = scenario.brandToken.id,
        schemaVersion = 1,
        s3Bucket = s3Bucket,
        s3Prefix = s3Prefix,
        issueCount = issueCount,
    )

    private fun prefix(runId: String = RUN_ID): String = "brand_pricing/msrp_violations/$runId/${scenario.brandToken.id}/"

    private fun expectedRun(createdCount: Int): MsrpViolationBatchRun = MsrpViolationBatchRun(
        runId = RUN_ID,
        runAt = RUN_AT,
        ingestedAt = clock.currentDateTime(),
        issueCount = BATCH_ISSUE_COUNT,
        createdCount = createdCount,
    )

    private fun uploadBatch(
        bucket: String = S3Buckets.getDataScienceBucket(env),
        prefix: String = prefix(),
        lastRowBrandToken: Token<BRAND> = scenario.brandToken,
        violatingCrawlToken: String = "cc_${UUID.randomUUID()}",
    ) {
        s3Client.put(
            bucket,
            "${prefix}part-00000.jsonl.gz",
            gzip(
                violationLine(VIOLATING_REFERENCE_MSRP_MINOR, violatingCrawlToken),
                violationLine(CONFORMING_REFERENCE_MSRP_MINOR, brandToken = lastRowBrandToken),
            ),
        )
        s3Client.put(
            bucket,
            "${prefix}part-00001.jsonl.gz",
            gzip(violationLine(VIOLATING_REFERENCE_MSRP_MINOR, canonicalCrawlToken = null)),
        )
    }

    private fun violationLine(
        referenceMsrpMinor: Long,
        canonicalCrawlToken: String? = "cc_${UUID.randomUUID()}",
        brandToken: Token<BRAND> = scenario.brandToken,
    ): String = JsonObject().apply {
        addProperty(MsrpViolationEventParser.BRAND_TOKEN, brandToken.id)
        addProperty(MsrpViolationEventParser.PRODUCT_OPTION_TOKEN, productOptionToken.id)
        addProperty(MsrpViolationEventParser.PRODUCT_TOKEN, scenario.productToken.id)
        addProperty(MsrpViolationEventParser.REFERENCE_MSRP_MINOR, referenceMsrpMinor)
        addProperty(MsrpViolationEventParser.CURRENCY, "USD")
        addProperty(MsrpViolationEventParser.CAPTURED_AT, Instant.ofEpochMilli(clock.currentTimeMillis()).toString())
        addProperty(MsrpViolationEventParser.STATUS, "PENDING")
        addProperty(MsrpViolationEventParser.RANKING_SCORE, 1)
        addProperty(MsrpViolationEventParser.IS_EGREGIOUS, true)
        addProperty(MsrpViolationEventParser.CANONICAL_CRAWL_TOKEN, canonicalCrawlToken)
    }.toString()

    private fun gzip(vararg lines: String): ByteArray {
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).bufferedWriter().use { writer ->
            for (line in lines) {
                writer.appendLine(line)
            }
        }
        return bytes.toByteArray()
    }

    private fun createCycle(
        windowStart: DateTime = clock.currentDateTime().minusDays(1),
        windowEnd: DateTime? = null,
        cooldownStartsAt: DateTime? = null,
    ) {
        transactor.callPrimary { session ->
            val dbCycle = cycleFactory.create(
                session = session,
                brandToken = scenario.brandToken,
                program = MSRP_ENFORCEMENT,
                windowStart = windowStart,
                computedAt = clock.currentDateTime(),
            )
            if (windowEnd != null) {
                dbCycle.windowEnd = windowEnd
                dbCycle.closeReason = BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE
                dbCycle.cooldownStartsAt = cooldownStartsAt
                session.update(dbCycle)
            }
        }
    }

    private fun createCooldownCycle() {
        val cooldownStartsAt = clock.currentDateTime().minusDays(MSRP_ENFORCEMENT_COOLDOWN_DAYS)
        createCycle(
            windowStart = cooldownStartsAt.minusDays(ENFORCEMENT_BLOCK_DAYS),
            windowEnd = cooldownStartsAt,
            cooldownStartsAt = cooldownStartsAt,
        )
    }

    private fun latestRun(): MsrpViolationBatchRun? = batchRunService.findLatest(scenario.brandToken, DAG_ID)

    private fun <T> withRecordedRun(runId: String = RUN_ID, block: DbBrandMsrpViolationBatchRun.() -> T): T =
        transactor.callPrimaryReadOnly { session ->
            BrandMsrpViolationBatchRunQueries.singleOrNullByRun(session, scenario.brandToken, DAG_ID, runId)!!.block()
        }

    private fun assertNoRecordedRun() {
        transactor.callPrimaryReadOnly { session ->
            assertThat(BrandMsrpViolationBatchRunQueries.singleOrNullByRun(session, scenario.brandToken, DAG_ID, RUN_ID)).isNull()
        }
    }

    private fun createdIssueCount(): Int = transactor.callPrimaryReadOnly { session ->
        session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.productOptionToken, productOptionToken)
        }.list().size
    }

    private fun cooldownExpirations(): Map<PricingProgram, DateTime> = transactor.callPrimaryReadOnly { session ->
        BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, scenario.brandToken)!!.cooldownExpirations
    }

    private fun cycles(): List<CycleSnapshot> = transactor.callPrimaryReadOnly { session ->
        BrandPricingIssueCycleQueries.findByBrandToken(session = session, brandToken = scenario.brandToken, maxResults = 10)
            .map { dbCycle ->
                CycleSnapshot(
                    token = dbCycle.token,
                    program = dbCycle.program,
                    windowEnd = dbCycle.windowEnd,
                    computedAt = dbCycle.computedAt,
                    version = dbCycle.version,
                    metadata = dbCycle.metadata,
                )
            }
    }

    private fun Product.optionToken(): Token<PRODUCT_OPTION> = options.single().token!!.toToken()
}

private data class CycleSnapshot(
    val token: Token<BRAND_PRICING_ISSUE_CYCLE>,
    val program: PricingProgram,
    val windowEnd: DateTime?,
    val computedAt: DateTime,
    val version: Long,
    val metadata: BrandPricingIssueCycleMetadata,
)
