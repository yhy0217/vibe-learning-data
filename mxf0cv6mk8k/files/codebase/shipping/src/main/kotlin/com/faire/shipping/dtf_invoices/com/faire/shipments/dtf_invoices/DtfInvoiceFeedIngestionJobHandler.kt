package com.faire.shipments.dtf_invoices

import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.DtfInvoiceChargeBreakdownModeEnum.DtfInvoiceChargeBreakdownMode
import com.faire.proto.shipping.DtfInvoiceFeedModeEnum.DtfInvoiceFeedMode
import com.faire.shipping.dtf_invoices.jobs.DtfInvoiceFeedIngestionJob
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeedModeResolver
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeedReporter
import com.faire.shipping.dtf_invoices.service.DtfInvoiceIngestionService
import com.faire.shipping.dtf_invoices.service.DtfInvoiceTrackingCodeCostWriter
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.time.Duration.Companion.minutes

private val LOCK_DURATION = 30.minutes
private const val SKIPPED_FEED_REASON = "Feed is SKIPPED, or has no recognized mode, in DTF_CARRIER_INVOICE_FEED_MODES"

/**
 * Emits a feed's ingestion metrics and logs through one [DtfInvoiceFeedReporter], apart from the per-charge decisions
 * [DtfInvoiceTrackingCodeCostWriter] logs. Each result handed over by [DtfInvoiceIngestionService] carries everything
 * the reporter needs.
 */
@OperationalDoc(
    purpose = "Ingests one Streamlined DTF carrier invoice feed: lists its unprocessed S3 objects, parses each " +
        "into DTF charges, stores at most one cost per shipment and moves accounted-for objects out of the feed " +
        "prefix. One job per DtfInvoiceFeed, published hourly by DtfInvoiceIngestionTask. How much of that runs is " +
        "the feed's mode in DTF_CARRIER_INVOICE_FEED_MODES: SKIPPED reads nothing and PARSE_ONLY stores nothing.",
    failureImpact = "That feed's carrier invoice charges are not stored for the run, delaying upfront DTF " +
        "reconciliation. Objects stay in the prefix and the next hourly run retries them; a charge still unstored " +
        "when the bucket's 90-day retention expires is lost. A failed run is not retried; the next hourly run is the " +
        "retry, and faire.shipping.dtf_invoice_feed.run records it as FAILED.",
)
@Singleton
@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceFeedIngestionJobHandler @Inject constructor(
    private val ingestionService: DtfInvoiceIngestionService,
    private val modeResolver: DtfInvoiceFeedModeResolver,
    private val jobLocker: JobLocker,
) : JobHandler<DtfInvoiceFeedIngestionJob> {
    override fun handle(job: DtfInvoiceFeedIngestionJob): JobRun {
        val mode = try {
            modeResolver.modeOf(job.feed)
        } catch (e: Exception) {
            DtfInvoiceFeedReporter(job.feed, DtfInvoiceFeedMode.DTF_INVOICE_FEED_MODE_UNKNOWN).fail(e)
            return JobRun.abort(e)
        }
        val reporter = DtfInvoiceFeedReporter(job.feed, mode)
        val (persistCosts, chargeBreakdownMode) = when (mode) {
            DtfInvoiceFeedMode.SKIPPED, DtfInvoiceFeedMode.DTF_INVOICE_FEED_MODE_UNKNOWN -> {
                reporter.skipDisabled()
                return JobRun.skip(SKIPPED_FEED_REASON)
            }
            DtfInvoiceFeedMode.PARSE_ONLY -> false to DtfInvoiceChargeBreakdownMode.PARSE
            DtfInvoiceFeedMode.ENABLED -> true to DtfInvoiceChargeBreakdownMode.STORE
        }
        return jobLocker.getLockAndDoWork(
            lockName = "dtf-invoice-feed-ingestion-${job.feed.name}",
            lockDuration = LOCK_DURATION,
            handleNotAcquired = { reason ->
                reporter.skipLocked(reason)
                JobRun.skip(reason)
            },
        ) { lockRefresher ->
            try {
                val listFailure = ingestionService.ingestFeed(job.feed, persistCosts, chargeBreakdownMode) { result ->
                    reporter.report(result)
                    lockRefresher.refreshLockOrThrow()
                }
                reporter.finish(listFailure)
                JobRun.done()
            } catch (e: Exception) {
                reporter.fail(e)
                JobRun.abort(e)
            }
        }
    }
}
