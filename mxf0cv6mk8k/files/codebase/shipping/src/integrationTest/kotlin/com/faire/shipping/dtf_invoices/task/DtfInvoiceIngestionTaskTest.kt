package com.faire.shipping.dtf_invoices.task

import com.faire.common.ResourceReader
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestAppender.LogData
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.vendor.amazon.s3.S3Bucket
import com.faire.core.vendor.amazon.s3.TypeSafeBucketS3Client
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.shipping.DtfInvoiceFeedModeEnum.DtfInvoiceFeedMode
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.dtf_invoices.jobs.DtfInvoiceFeedIngestionJob
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.DHL_DUTY_INVOICES
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.DHL_SFTP
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.FEDEX_US_CA
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.UPS_EDI
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRetainedReason
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceChargeUnresolvedShipmentMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceFeedLabelScope
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceFeedRunMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceObjectListedMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceObjectProcessedMetric
import com.faire.tasks.TestTaskRunner
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceFeedRunMetric.Outcome as FeedRunOutcome
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceObjectListedMetric.Outcome as ListedOutcome
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceObjectProcessedMetric.Outcome as ObjectOutcome

private const val BUCKET_NAME = "shipping-carrier-dtf-invoices"
private const val FEDEX_FIXTURE = "dtf_invoices/fedex_us_ca_invoices.csv"
private const val PARSED_CHARGE_LOG = "Parsed DTF carrier invoice charge"
private const val PARSED_INVOICE_FILE_LOG = "Parsed DTF carrier invoice file"
private const val FEED_SUMMARY_LOG = "DTF carrier invoice ingestion feed summary"
private const val UNRECOGNIZED_LAYOUT_LOG = "DTF carrier invoice has an unrecognized CSV layout"
private const val CONSIGNEE_NAME = "Jane Doe"
private val FEED_LABEL = DtfInvoiceFeedLabelScope.Labels.FEED

@MiskTest(startService = true)
@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceIngestionTaskTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var typeSafeBucketS3Client: TypeSafeBucketS3Client

    @Inject
    private lateinit var s3BucketFactory: S3Bucket.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @BeforeEach
    fun setUp() {
        jobPublisher.clearAllJobs()
        Logger.addExternalLoggerFactory(TestInfoAppender.getFactory())
        Logger.addExternalLoggerFactory(TestWarningAppender.getFactory())
        TestInfoAppender.reset()
        TestWarningAppender.reset()
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `an unrecognized layout is reported without the cell value that failed to match`() {
        val bucket = s3BucketFactory.forName(BUCKET_NAME)
        typeSafeBucketS3Client.put(
            bucket,
            "${FEDEX_US_CA.s3Prefix}renamed-columns.csv",
            "\"$CONSIGNEE_NAME\",\"221B Baker Street\",\"20260813\"\n",
        )

        runIngestion()

        val mismatchLog = TestWarningAppender.takeLastEntryContaining { it.message == UNRECOGNIZED_LAYOUT_LOG }!!
        val mismatches = mismatchLog.metadata.getValue(CustomLogDetails.key("mismatches")) as String
        assertThat(mismatches).contains("0:Bill to Account Number", "10:Net Charge Amount")
        assertThat(mismatches).doesNotContain(CONSIGNEE_NAME, "221B Baker Street")
        assertThat(mismatchLog.metadata).doesNotContainKey(CustomLogDetails.key("actualValue"))
        assertObjectProcessed(FEDEX_US_CA, ObjectOutcome.UNRECOGNIZED_LAYOUT, 1)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `ingestion task successfully streams CSVs across feeds`() {
        val bucket = s3BucketFactory.forName(BUCKET_NAME)
        val fedexKey = "${FEDEX_US_CA.s3Prefix}fedex.csv"
        typeSafeBucketS3Client.put(bucket, fedexKey, ResourceReader.read(FEDEX_FIXTURE))

        runIngestion()

        val chargeLogs = TestInfoAppender.takeLastEntriesContaining { it.message == PARSED_CHARGE_LOG }
        assertThat(chargeLogs.count { it.metadata[CustomLogDetails.key("feed")] == DHL_DUTY_INVOICES.name })
            .isEqualTo(0)
        assertThat(chargeLogs.count { it.metadata[CustomLogDetails.key("feed")] == FEDEX_US_CA.name })
            .isEqualTo(5)
        assertParsedChargeLog(
            logs = chargeLogs,
            feed = FEDEX_US_CA,
            key = fedexKey,
            carrierInvoiceId = "260276142",
            invoiceDate = "2026-08-13",
            trackingCode = "875384370473",
            accountNumber = "208232737",
            netChargeAmount = "70.51",
            invoiceCurrency = "USD",
        )
        assertParsedChargeLog(
            logs = chargeLogs,
            feed = FEDEX_US_CA,
            key = fedexKey,
            carrierInvoiceId = "260400001",
            invoiceDate = "2026-08-19",
            trackingCode = "875384370001",
            accountNumber = "208232737",
            netChargeAmount = "20.00",
            invoiceCurrency = "USD",
        )
        assertParsedChargeLog(
            logs = chargeLogs,
            feed = FEDEX_US_CA,
            key = fedexKey,
            carrierInvoiceId = "260400001",
            invoiceDate = "2026-08-19",
            trackingCode = "875384370002",
            accountNumber = "208232737",
            netChargeAmount = "30.00",
            invoiceCurrency = "USD",
        )
        assertParsedChargeLog(
            logs = chargeLogs,
            feed = FEDEX_US_CA,
            key = fedexKey,
            carrierInvoiceId = "260581750",
            invoiceDate = "2026-08-19",
            trackingCode = "875384370474",
            accountNumber = "208232737",
            netChargeAmount = "34.25",
            invoiceCurrency = "USD",
        )
        assertParsedChargeLog(
            logs = chargeLogs,
            feed = FEDEX_US_CA,
            key = fedexKey,
            carrierInvoiceId = "926901761",
            invoiceDate = "2026-08-13",
            trackingCode = "998000000001",
            accountNumber = "208232737",
            netChargeAmount = "5.03",
            invoiceCurrency = "USD",
        )

        val parsedLogs = TestInfoAppender.takeLastEntriesContaining { it.message == PARSED_INVOICE_FILE_LOG }
        assertThat(parsedLogs).hasSize(1)
        assertParsedInvoiceFileLog(
            logs = parsedLogs,
            feed = FEDEX_US_CA,
            key = fedexKey,
            rowsParsed = 5,
            rowsSkipped = 0,
            rowsRejected = 0,
            chargesParsed = 5,
            skipReasonCounts = "",
            accountNumbers = "208232737",
            distinctCarrierInvoiceIds = 4,
            minInvoiceDate = "2026-08-13",
            maxInvoiceDate = "2026-08-19",
            rowsRejectedUnattributable = 0,
        )

        val summaryLogs = TestInfoAppender.takeLastEntriesContaining { it.message == FEED_SUMMARY_LOG }
        assertThat(summaryLogs).hasSize(3)
        assertFeedSummaryLog(
            logs = summaryLogs,
            feed = DHL_DUTY_INVOICES,
            prefixEmpty = true,
            objectsListed = 0,
            objectsFetched = 0,
            rowsSkipped = 0,
        )
        assertFeedSummaryLog(
            logs = summaryLogs,
            feed = FEDEX_US_CA,
            prefixEmpty = false,
            objectsListed = 1,
            objectsFetched = 1,
            rowsSkipped = 0,
        )
        assertFeedSummaryLog(
            logs = summaryLogs,
            feed = UPS_EDI,
            prefixEmpty = true,
            objectsListed = 0,
            objectsFetched = 0,
            rowsSkipped = 0,
        )

        for (feed in DtfInvoiceFeed.entries - DHL_SFTP) {
            assertFeedRun(feed, FeedRunOutcome.OK)
        }
        assertFeedRun(DHL_SFTP, FeedRunOutcome.SKIPPED_DISABLED, DtfInvoiceFeedMode.SKIPPED)
        assertThatMetric(DtfInvoiceObjectListedMetric)
            .withLabels(
                FEED_LABEL withValue FEDEX_US_CA,
                DtfInvoiceObjectListedMetric.Labels.OUTCOME withValue ListedOutcome.RETAINED,
                DtfInvoiceObjectListedMetric.Labels.REASON withValue DtfInvoiceRetainedReason.UNRESOLVED_CHARGES,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
        assertThatMetric(DtfInvoiceChargeUnresolvedShipmentMetric)
            .withLabels(
                FEED_LABEL withValue FEDEX_US_CA,
                DtfInvoiceChargeUnresolvedShipmentMetric.Labels.REASON withValue
                    DtfInvoiceChargeUnresolvedShipmentMetric.Reason.NO_MATCHING_SHIPMENT,
            )
            .hasCountOf(5)
        assertObjectProcessed(FEDEX_US_CA, ObjectOutcome.SUCCESS, 1)
    }

    private fun runIngestion() {
        taskRunner.runTask<DtfInvoiceIngestionTask>()
        jobPublisher.processJobsOfType<DtfInvoiceFeedIngestionJob>()
    }

    private fun assertFeedRun(
        feed: DtfInvoiceFeed,
        outcome: FeedRunOutcome,
        mode: DtfInvoiceFeedMode = DtfInvoiceFeedMode.ENABLED,
    ) {
        assertThatMetric(DtfInvoiceFeedRunMetric)
            .withLabels(
                FEED_LABEL withValue feed,
                DtfInvoiceFeedRunMetric.Labels.MODE withValue mode,
                DtfInvoiceFeedRunMetric.Labels.OUTCOME withValue outcome,
            )
            .hasCountOf(1)
    }

    private fun assertObjectProcessed(feed: DtfInvoiceFeed, outcome: ObjectOutcome, count: Int) {
        assertThatMetric(DtfInvoiceObjectProcessedMetric)
            .withLabels(FEED_LABEL withValue feed, DtfInvoiceObjectProcessedMetric.Labels.OUTCOME withValue outcome)
            .hasCountOf(count)
            .recordedNoOtherMetrics()
    }

    private fun assertParsedChargeLog(
        logs: List<LogData>,
        feed: DtfInvoiceFeed,
        key: String,
        carrierInvoiceId: String,
        invoiceDate: String,
        trackingCode: String,
        accountNumber: String,
        netChargeAmount: String,
        invoiceCurrency: String,
    ) {
        with(
            logs.single {
                it.metadata[CustomLogDetails.key("feed")] == feed.name &&
                    it.metadata[CustomLogDetails.key("carrierInvoiceId")] == carrierInvoiceId &&
                    it.metadata[CustomLogDetails.key("trackingCode")] == trackingCode
            },
        ) {
            assertThat(metadata).containsEntry(CustomLogDetails.key("carrier"), feed.invoiceFormat.shipmentCarrier.name)
            assertThat(metadata).containsEntry(CustomLogDetails.key("key"), key)
            assertThat(metadata).containsEntry(CustomLogDetails.key("invoiceDate"), invoiceDate)
            assertThat(metadata).containsEntry(CustomLogDetails.key("trackingCode"), trackingCode)
            assertThat(metadata).containsEntry(CustomLogDetails.key("accountNumber"), accountNumber)
            assertThat(metadata).containsEntry(CustomLogDetails.key("netChargeAmount"), netChargeAmount)
            assertThat(metadata).containsEntry(CustomLogDetails.key("invoiceCurrency"), invoiceCurrency)
        }
    }

    private fun assertParsedInvoiceFileLog(
        logs: List<LogData>,
        feed: DtfInvoiceFeed,
        key: String,
        rowsParsed: Int,
        rowsSkipped: Int,
        rowsRejected: Int,
        chargesParsed: Int,
        skipReasonCounts: String,
        accountNumbers: String,
        distinctCarrierInvoiceIds: Int,
        minInvoiceDate: String,
        maxInvoiceDate: String,
        rowsRejectedUnattributable: Int,
    ) {
        with(logs.single { it.metadata[CustomLogDetails.key("feed")] == feed.name }) {
            assertThat(metadata).containsEntry(CustomLogDetails.key("carrier"), feed.invoiceFormat.shipmentCarrier.name)
            assertThat(metadata).containsEntry(CustomLogDetails.key("key"), key)
            assertThat(metadata).containsEntry(CustomLogDetails.key("rowsParsed"), rowsParsed)
            assertThat(metadata).containsEntry(CustomLogDetails.key("rowsSkipped"), rowsSkipped)
            assertThat(metadata).containsEntry(CustomLogDetails.key("rowsRejected"), rowsRejected)
            assertThat(metadata).containsEntry(
                CustomLogDetails.key("rowsRejectedUnattributable"),
                rowsRejectedUnattributable,
            )
            assertThat(metadata).containsEntry(CustomLogDetails.key("chargesParsed"), chargesParsed)
            assertThat(metadata).containsEntry(CustomLogDetails.key("chargesDiscarded"), 0)
            assertThat(metadata).containsEntry(CustomLogDetails.key("skipReasonCounts"), skipReasonCounts)
            assertThat(metadata).containsEntry(CustomLogDetails.key("accountNumbers"), accountNumbers)
            assertThat(metadata).containsEntry(CustomLogDetails.key("distinctCarrierInvoiceIds"), distinctCarrierInvoiceIds)
            assertThat(metadata).containsEntry(CustomLogDetails.key("minInvoiceDate"), minInvoiceDate)
            assertThat(metadata).containsEntry(CustomLogDetails.key("maxInvoiceDate"), maxInvoiceDate)
            assertThat(metadata).containsKey(CustomLogDetails.key("sizeBytes"))
            assertThat(metadata).containsKey(CustomLogDetails.key("lastModified"))
            assertThat(metadata).containsKey(CustomLogDetails.key("moveOutcome"))
            assertThat(metadata).containsKey(CustomLogDetails.key("retainedReason"))
        }
    }

    private fun assertFeedSummaryLog(
        logs: List<LogData>,
        feed: DtfInvoiceFeed,
        prefixEmpty: Boolean,
        objectsListed: Int,
        objectsFetched: Int,
        rowsSkipped: Int,
    ) {
        with(logs.single { it.metadata[CustomLogDetails.key("feed")] == feed.name }) {
            assertThat(metadata).containsEntry(CustomLogDetails.key("carrier"), feed.invoiceFormat.shipmentCarrier.name)
            assertThat(metadata).containsEntry(CustomLogDetails.key("prefixEmpty"), prefixEmpty)
            assertThat(metadata).containsEntry(CustomLogDetails.key("listFailed"), false)
            assertThat(metadata).containsEntry(CustomLogDetails.key("objectsListed"), objectsListed)
            assertThat(metadata).containsEntry(CustomLogDetails.key("objectsFetched"), objectsFetched)
            assertThat(metadata).containsEntry(CustomLogDetails.key("objectsFailed"), 0)
            assertThat(metadata).containsEntry(CustomLogDetails.key("objectsWithUnrecognizedLayout"), 0)
            assertThat(metadata).containsEntry(CustomLogDetails.key("objectsMovedToProcessed"), 0)
            assertThat(metadata).containsEntry(CustomLogDetails.key("objectsMovedToFailed"), 0)
            assertThat(metadata).containsEntry(CustomLogDetails.key("objectsMoveFailed"), 0)
            assertThat(metadata).containsEntry(CustomLogDetails.key("rowsSkipped"), rowsSkipped)
        }
    }
}
