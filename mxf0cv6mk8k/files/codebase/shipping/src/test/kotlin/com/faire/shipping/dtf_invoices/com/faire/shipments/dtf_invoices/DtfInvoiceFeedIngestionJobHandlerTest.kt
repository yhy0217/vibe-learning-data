package com.faire.shipments.dtf_invoices

import com.faire.core.jobqueue.FakeJobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.proto.shipping.DtfInvoiceChargeBreakdownModeEnum.DtfInvoiceChargeBreakdownMode
import com.faire.proto.shipping.DtfInvoiceFeedModeEnum.DtfInvoiceFeedMode
import com.faire.shipping.dtf_invoices.jobs.DtfInvoiceFeedIngestionJob
import com.faire.shipping.dtf_invoices.service.DtfInvoiceCostWrite
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.FEDEX_US_CA
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.UPS_EDI
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeedModeResolver
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFileParse
import com.faire.shipping.dtf_invoices.service.DtfInvoiceIngestionService
import com.faire.shipping.dtf_invoices.service.DtfInvoiceMoveDestination
import com.faire.shipping.dtf_invoices.service.DtfInvoiceMoveOutcome
import com.faire.shipping.dtf_invoices.service.DtfInvoiceObjectResult
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceFeedLabelScope
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceFeedRunMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceObjectListedMetric
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceFeedRunMetric.Outcome as FeedRunOutcome
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceObjectListedMetric.Outcome as ListedOutcome

private const val OBJECT_KEY = "files/invoices/csvs/fedex/us_cad/fedex.csv"
private const val SKIPPED_FEED_REASON = "Feed is SKIPPED, or has no recognized mode, in DTF_CARRIER_INVOICE_FEED_MODES"
private val FEED = DtfInvoiceFeedLabelScope.Labels.FEED
private val FEED_RUN_OUTCOME = DtfInvoiceFeedRunMetric.Labels.OUTCOME
private val FEED_RUN_MODE = DtfInvoiceFeedRunMetric.Labels.MODE
private val LISTED_OUTCOME = DtfInvoiceObjectListedMetric.Labels.OUTCOME

@TagProductArea(ProductArea.DUTIES)
@ExtendWith(TestMetricsExtension::class)
internal class DtfInvoiceFeedIngestionJobHandlerTest {
    private val ingestionService = mockk<DtfInvoiceIngestionService>()
    private val modeResolver = mockk<DtfInvoiceFeedModeResolver>()
    private val jobLocker = FakeJobLocker()
    private val handler = DtfInvoiceFeedIngestionJobHandler(ingestionService, modeResolver, jobLocker)
    private val ingestCalls = mutableListOf<Triple<DtfInvoiceFeed, Boolean, DtfInvoiceChargeBreakdownMode>>()

    @BeforeEach
    fun setUp() {
        every { modeResolver.modeOf(any()) } returns DtfInvoiceFeedMode.ENABLED
        every { ingestionService.ingestFeed(any(), any(), any(), any()) } answers {
            ingestCalls += Triple(firstArg(), secondArg(), thirdArg())
            null
        }
    }

    @Test
    fun `reports each object of the job's feed and finishes the feed`() {
        every {
            ingestionService.ingestFeed(FEDEX_US_CA, persistCosts = true, chargeBreakdownMode = any(), onObject = any())
        } answers {
            lastArg<(DtfInvoiceObjectResult) -> Unit>()(parsed())
            null
        }

        val jobRun = handler.handle(DtfInvoiceFeedIngestionJob(FEDEX_US_CA))

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertFeedRun(FEDEX_US_CA, FeedRunOutcome.OK)
        assertThatMetric(DtfInvoiceObjectListedMetric)
            .withLabels(FEED withValue FEDEX_US_CA, LISTED_OUTCOME withValue ListedOutcome.PROCESSED)
            .hasCountOf(1)
    }

    @Test
    fun `a listing failure finishes the feed as LIST_FAILED without failing the job`() {
        every { ingestionService.ingestFeed(UPS_EDI, any(), any(), any()) } returns IllegalStateException("s3 is down")

        val jobRun = handler.handle(DtfInvoiceFeedIngestionJob(UPS_EDI))

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertFeedRun(UPS_EDI, FeedRunOutcome.LIST_FAILED)
    }

    @Test
    fun `records a locked skip without ingesting while another run of the feed holds the lock`() {
        jobLocker.reasonForNotAcquiringLock = "lock held"

        val jobRun = handler.handle(DtfInvoiceFeedIngestionJob(FEDEX_US_CA))

        assertThat(jobRun).isEqualTo(JobRun.skip("lock held"))
        assertThat(ingestCalls).isEmpty()
        assertFeedRun(FEDEX_US_CA, FeedRunOutcome.SKIPPED_LOCKED)
    }

    @Test
    fun `a SKIPPED feed records the skip without taking the lock or ingesting`() {
        every { modeResolver.modeOf(FEDEX_US_CA) } returns DtfInvoiceFeedMode.SKIPPED
        jobLocker.reasonForNotAcquiringLock = "lock held"

        val jobRun = handler.handle(DtfInvoiceFeedIngestionJob(FEDEX_US_CA))

        assertThat(jobRun).isEqualTo(JobRun.skip(SKIPPED_FEED_REASON))
        assertThat(ingestCalls).isEmpty()
        assertFeedRun(FEDEX_US_CA, FeedRunOutcome.SKIPPED_DISABLED, DtfInvoiceFeedMode.SKIPPED)
    }

    @Test
    fun `a feed with no recognized mode is skipped and recorded under the unknown mode`() {
        every { modeResolver.modeOf(FEDEX_US_CA) } returns DtfInvoiceFeedMode.DTF_INVOICE_FEED_MODE_UNKNOWN

        val jobRun = handler.handle(DtfInvoiceFeedIngestionJob(FEDEX_US_CA))

        assertThat(jobRun).isEqualTo(JobRun.skip(SKIPPED_FEED_REASON))
        assertThat(ingestCalls).isEmpty()
        assertFeedRun(FEDEX_US_CA, FeedRunOutcome.SKIPPED_DISABLED, DtfInvoiceFeedMode.DTF_INVOICE_FEED_MODE_UNKNOWN)
    }

    @Test
    fun `a PARSE_ONLY feed is ingested parsing charge breakdowns without storing costs and its run carries the mode`() {
        every { modeResolver.modeOf(FEDEX_US_CA) } returns DtfInvoiceFeedMode.PARSE_ONLY

        val jobRun = handler.handle(DtfInvoiceFeedIngestionJob(FEDEX_US_CA))

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertThat(ingestCalls).containsExactly(Triple(FEDEX_US_CA, false, DtfInvoiceChargeBreakdownMode.PARSE))
        assertFeedRun(FEDEX_US_CA, FeedRunOutcome.OK, DtfInvoiceFeedMode.PARSE_ONLY)
    }

    @Test
    fun `a feed whose mode cannot be read fails the run without a retry or ingesting`() {
        val cause = IllegalStateException("settings read failed")
        every { modeResolver.modeOf(FEDEX_US_CA) } throws cause

        val jobRun = handler.handle(DtfInvoiceFeedIngestionJob(FEDEX_US_CA))

        assertThat(jobRun).isEqualTo(JobRun.abort(cause))
        assertThat(jobRun.retry).isFalse()
        assertThat(ingestCalls).isEmpty()
        assertFeedRun(FEDEX_US_CA, FeedRunOutcome.FAILED, DtfInvoiceFeedMode.DTF_INVOICE_FEED_MODE_UNKNOWN)
    }

    @Test
    fun `an ENABLED feed is ingested storing costs with their charge breakdowns`() {
        val jobRun = handler.handle(DtfInvoiceFeedIngestionJob(FEDEX_US_CA))

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertThat(ingestCalls).containsExactly(Triple(FEDEX_US_CA, true, DtfInvoiceChargeBreakdownMode.STORE))
    }

    @Test
    fun `a run that throws partway still records the objects it reported and fails the feed without a retry`() {
        val cause = IllegalStateException("s3 read failed")
        every { ingestionService.ingestFeed(FEDEX_US_CA, any(), any(), any()) } answers {
            lastArg<(DtfInvoiceObjectResult) -> Unit>()(parsed())
            throw cause
        }

        val jobRun = handler.handle(DtfInvoiceFeedIngestionJob(FEDEX_US_CA))

        assertThat(jobRun).isEqualTo(JobRun.abort(cause))
        assertThat(jobRun.retry).isFalse()
        assertFeedRun(FEDEX_US_CA, FeedRunOutcome.FAILED)
        assertThatMetric(DtfInvoiceFeedRunMetric)
            .withLabels(
                FEED withValue FEDEX_US_CA,
                FEED_RUN_MODE withValue DtfInvoiceFeedMode.ENABLED,
                FEED_RUN_OUTCOME withValue FeedRunOutcome.OK,
            )
            .recordedNoMetrics()
        assertThatMetric(DtfInvoiceObjectListedMetric)
            .withLabels(FEED withValue FEDEX_US_CA, LISTED_OUTCOME withValue ListedOutcome.PROCESSED)
            .hasCountOf(1)
    }

    private fun assertFeedRun(
        feed: DtfInvoiceFeed,
        outcome: FeedRunOutcome,
        mode: DtfInvoiceFeedMode = DtfInvoiceFeedMode.ENABLED,
    ) {
        assertThatMetric(DtfInvoiceFeedRunMetric)
            .withLabels(FEED withValue feed, FEED_RUN_MODE withValue mode, FEED_RUN_OUTCOME withValue outcome)
            .hasCountOf(1)
    }

    private fun parsed(): DtfInvoiceObjectResult.Parsed =
        DtfInvoiceObjectResult.Parsed(
            key = OBJECT_KEY,
            sizeBytes = 1_024L,
            lastModified = DateTime.parse("2026-09-03T00:00:00Z"),
            parse = DtfInvoiceFileParse.Parsed(
                charges = listOf(),
                rowsParsed = 0,
                skipped = listOf(),
                rejected = listOf(),
                discardedGroups = listOf(),
            ),
            write = DtfInvoiceCostWrite.Completed(
                inserted = 0,
                skippedDuplicateCharge = 0,
                skippedAlreadyCosted = 0,
                skippedIncompleteBreakdown = 0,
                chargesNoMatchingShipment = 0,
                chargesMatchedUnexpectedCarrier = 0,
                chargesMatchedMultipleShipments = 0,
                chargesMatchedNonSwf = 0,
            ),
            moveOutcome = DtfInvoiceMoveOutcome.Moved(DtfInvoiceMoveDestination.PROCESSED),
        )
}
