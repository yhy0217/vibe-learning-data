package com.faire.shipping.dtf_invoices.service

import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.DtfInvoiceFeedModeEnum.DtfInvoiceFeedMode
import com.faire.shipping.dtf_invoices.service.DtfInvoiceObjectResult.Failed
import com.faire.shipping.dtf_invoices.service.DtfInvoiceObjectResult.Parsed
import com.faire.shipping.dtf_invoices.service.DtfInvoiceObjectResult.UnrecognizedLayout
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceChargeAmountMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceChargeBreakdownMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceChargeDiscardReasonMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceChargeProcessedMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceChargeUnresolvedShipmentMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceCostWrittenMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceFeedRunMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceObjectListedMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceObjectProcessedMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceRowProcessedMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceRowRejectionReasonMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceChargeBreakdownMetric.Outcome as ChargeBreakdownOutcome
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceChargeDiscardReasonMetric.Reason as MetricDiscardReason
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceChargeProcessedMetric.Outcome as ChargeOutcome
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceChargeUnresolvedShipmentMetric.Reason as UnresolvedShipmentReason
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceCostWrittenMetric.Outcome as CostOutcome
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceFeedRunMetric.Outcome as FeedRunOutcome
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceObjectListedMetric.Outcome as ListedOutcome
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceObjectProcessedMetric.Outcome as ObjectOutcome
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceRowProcessedMetric.Outcome as RowOutcome
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceRowRejectionReasonMetric.Reason as MetricRejectionReason
import org.joda.money.Money as JodaMoney

private val logger = Logger.getLogger(ProductArea.DUTIES)
private val CHARGE_CODE_KEY_SEPARATORS = Regex("[^a-z0-9]+")

/**
 * Emits one feed's ingestion metrics and logs: [report] for each object as the service hands it over, keeping only
 * running counts, then [finish] once the feed's listing has been worked through, or [fail] if the run threw partway.
 * [skipLocked] stands in for the whole run when another run of the feed holds its lock, and [skipDisabled] when the
 * feed's [mode] is SKIPPED or unknown. Every run metric and every log line from this reporter carries [mode].
 */
internal class DtfInvoiceFeedReporter(
    private val feed: DtfInvoiceFeed,
    private val mode: DtfInvoiceFeedMode,
) {
    private val summary = DtfInvoiceFeedSummary()

    fun report(result: DtfInvoiceObjectResult) {
        val listed = listedOutcome(result)
        recordObjectMetrics(result, listed)
        logObject(result, listed)
        summary.add(result)
    }

    fun finish(listFailure: Throwable?) {
        recordRun(if (listFailure != null) FeedRunOutcome.LIST_FAILED else FeedRunOutcome.OK)
        if (listFailure != null) {
            logger.warn(
                message = "Failed to list DTF carrier invoice prefix",
                metadata = CustomLogDetails.metadata(feedMetadata() + mapOf("s3Prefix" to feed.s3Prefix)),
                throwable = listFailure,
            )
        }
        logSummary(listFailed = listFailure != null, runFailed = false)
    }

    fun fail(cause: Throwable) {
        recordRun(FeedRunOutcome.FAILED)
        logger.warn(
            message = "DTF carrier invoice ingestion feed run failed",
            metadata = CustomLogDetails.metadata(feedMetadata()),
            throwable = cause,
        )
        logSummary(listFailed = false, runFailed = true)
    }

    fun skipLocked(reason: String) {
        recordRun(FeedRunOutcome.SKIPPED_LOCKED)
        logger.warn(
            message = "Skipped DTF carrier invoice ingestion feed run because another run holds its lock",
            metadata = CustomLogDetails.metadata(feedMetadata() + mapOf("reason" to reason)),
        )
    }

    fun skipDisabled() {
        recordRun(FeedRunOutcome.SKIPPED_DISABLED)
        logger.info(
            message = "Skipped DTF carrier invoice ingestion feed run because the feed is SKIPPED or has no recognized mode",
            metadata = CustomLogDetails.metadata(feedMetadata()),
        )
    }

    private fun recordRun(outcome: FeedRunOutcome) {
        DtfInvoiceFeedRunMetric.record(feed = feed, mode = mode, outcome = outcome)
    }

    private fun logSummary(listFailed: Boolean, runFailed: Boolean) {
        logger.info(
            message = "DTF carrier invoice ingestion feed summary",
            metadata = CustomLogDetails.metadata(
                feedMetadata() + mapOf(
                    "prefixEmpty" to (!listFailed && !runFailed && summary.objectsListed == 0),
                    "listFailed" to listFailed,
                    "runFailed" to runFailed,
                    "objectsListed" to summary.objectsListed,
                    "objectsFetched" to summary.objectsFetched,
                    "objectsFailed" to summary.objectsFailed,
                    "objectsWithUnrecognizedLayout" to summary.objectsWithUnrecognizedLayout,
                    "objectsMovedToProcessed" to summary.objectsMovedToProcessed,
                    "objectsMovedToFailed" to summary.objectsMovedToFailed,
                    "objectsMoveFailed" to summary.objectsMoveFailed,
                    "rowsParsed" to summary.rowsParsed,
                    "rowsSkipped" to summary.rowsSkipped,
                    "rowsRejected" to summary.rowsRejected,
                    "chargesParsed" to summary.chargesParsed,
                    "chargesDiscarded" to summary.chargesDiscarded,
                ),
            ),
        )
    }

    private fun feedMetadata(): Map<String, Any> = mapOf(
        "feed" to feed.name,
        "carrier" to feed.invoiceFormat.shipmentCarrier.name,
        "mode" to mode.name,
    )

    private fun recordObjectMetrics(result: DtfInvoiceObjectResult, listed: ListedObject) {
        DtfInvoiceObjectListedMetric.record(feed, listed.outcome, 1, listed.reason)

        val outcome = when (result) {
            is Parsed -> when (result.write) {
                is DtfInvoiceCostWrite.Failed -> ObjectOutcome.PERSIST_FAILED
                is DtfInvoiceCostWrite.Completed, DtfInvoiceCostWrite.PersistenceDisabled -> ObjectOutcome.SUCCESS
            }
            is UnrecognizedLayout -> ObjectOutcome.UNRECOGNIZED_LAYOUT
            is Failed -> result.stage.metricOutcome()
        }
        DtfInvoiceObjectProcessedMetric.record(feed, outcome)

        if (result is Parsed) {
            recordRowMetrics(result.parse)
            recordChargeMetrics(result.parse)
            val write = result.write
            if (write is DtfInvoiceCostWrite.Completed) {
                recordCostWriteMetrics(write)
            }
        }
    }

    private fun recordCostWriteMetrics(write: DtfInvoiceCostWrite.Completed) {
        DtfInvoiceCostWrittenMetric.record(feed, CostOutcome.INSERTED, write.inserted)
        DtfInvoiceCostWrittenMetric.record(feed, CostOutcome.SKIPPED_DUPLICATE_CHARGE, write.skippedDuplicateCharge)
        DtfInvoiceCostWrittenMetric.record(feed, CostOutcome.SKIPPED_ALREADY_COSTED, write.skippedAlreadyCosted)
        DtfInvoiceCostWrittenMetric.record(feed, CostOutcome.SKIPPED_INCOMPLETE_BREAKDOWN, write.skippedIncompleteBreakdown)
        DtfInvoiceChargeUnresolvedShipmentMetric.record(
            feed = feed,
            reason = UnresolvedShipmentReason.NO_MATCHING_SHIPMENT,
            count = write.chargesNoMatchingShipment,
        )
        DtfInvoiceChargeUnresolvedShipmentMetric.record(
            feed = feed,
            reason = UnresolvedShipmentReason.MATCHED_MULTIPLE_SHIPMENTS,
            count = write.chargesMatchedMultipleShipments,
        )
        DtfInvoiceChargeUnresolvedShipmentMetric.record(
            feed = feed,
            reason = UnresolvedShipmentReason.MATCHED_UNEXPECTED_CARRIER,
            count = write.chargesMatchedUnexpectedCarrier,
        )
        DtfInvoiceChargeUnresolvedShipmentMetric.record(
            feed = feed,
            reason = UnresolvedShipmentReason.MATCHED_NON_SWF,
            count = write.chargesMatchedNonSwf,
        )
    }

    private fun recordRowMetrics(parse: DtfInvoiceFileParse.Parsed) {
        DtfInvoiceRowProcessedMetric.record(feed, RowOutcome.PARSED, parse.rowsParsed)
        val (unattributable, attributable) = parse.rejected.partition { it.chargeKey == null }
        DtfInvoiceRowProcessedMetric.record(feed, RowOutcome.REJECTED, attributable.size)
        DtfInvoiceRowProcessedMetric.record(feed, RowOutcome.UNATTRIBUTABLE, unattributable.size)
        for ((outcome, count) in parse.skipped.groupingBy { it.reason.metricOutcome() }.eachCount()) {
            DtfInvoiceRowProcessedMetric.record(feed, outcome, count)
        }

        val reasonCounts = parse.rejected
            .flatMap { it.rejectionReasons }
            .groupingBy { it.metricReason() }
            .eachCount()
        for ((reason, count) in reasonCounts) {
            DtfInvoiceRowRejectionReasonMetric.record(feed, reason, count)
        }
    }

    private fun recordChargeMetrics(parse: DtfInvoiceFileParse.Parsed) {
        DtfInvoiceChargeProcessedMetric.record(feed, ChargeOutcome.ACCEPTED, parse.charges.size)
        DtfInvoiceChargeProcessedMetric.record(feed, ChargeOutcome.DISCARDED, parse.discardedGroups.size)
        for (charge in parse.charges) {
            DtfInvoiceChargeAmountMetric.record(feed, charge.invoiceCurrency, charge.netChargeAmountMinor)
        }
        val chargeBreakdownOutcomeCounts = parse.charges
            .mapNotNull { it.breakdown.metricOutcome() }
            .groupingBy { it }
            .eachCount()
        for ((outcome, count) in chargeBreakdownOutcomeCounts) {
            DtfInvoiceChargeBreakdownMetric.record(feed, outcome, count)
        }

        val reasonCounts = parse.discardedGroups
            .flatMap { it.discardReasons }
            .groupingBy { it.metricReason() }
            .eachCount()
        for ((reason, count) in reasonCounts) {
            DtfInvoiceChargeDiscardReasonMetric.record(feed, reason, count)
        }
    }

    private fun logObject(result: DtfInvoiceObjectResult, listed: ListedObject) {
        when (result) {
            is Parsed -> logParsedObject(result, listed)
            is UnrecognizedLayout -> logger.warn(
                message = "DTF carrier invoice has an unrecognized CSV layout",
                metadata = CustomLogDetails.metadata(
                    objectMetadata(result) + mapOf(
                        "mismatches" to result.mismatches.joinToString { mismatch ->
                            "${mismatch.index}:${mismatch.expectedHeaderName}"
                        },
                    ),
                ),
            )
            is Failed -> logger.warn(
                message = "Failed to ingest DTF carrier invoice",
                metadata = CustomLogDetails.metadata(objectMetadata(result)),
                throwable = result.cause,
            )
        }
    }

    private fun logParsedObject(result: Parsed, listed: ListedObject) {
        val parse = result.parse
        for (charge in parse.charges) {
            logParsedCharge(result, charge)
            logIncompleteChargeBreakdown(result, charge)
        }
        for (rejected in parse.rejected) {
            logRejectedRow(result, rejected)
        }
        for (discardedGroup in parse.discardedGroups) {
            logDiscardedGroup(result, discardedGroup)
        }
        logUnrecognizedAccountNumbers(result)
        logUnmappedChargeCodes(result)
        val write = result.write
        if (write is DtfInvoiceCostWrite.Failed) {
            logger.warn(
                message = "Failed to persist DTF carrier invoice charges",
                metadata = CustomLogDetails.metadata(objectMetadata(result)),
                throwable = write.cause,
            )
        }
        val moveOutcome = result.moveOutcome
        if (moveOutcome is DtfInvoiceMoveOutcome.MoveFailed) {
            logger.warn(
                message = "Failed to move DTF carrier invoice out of its feed prefix",
                metadata = CustomLogDetails.metadata(objectMetadata(result)),
                throwable = moveOutcome.cause,
            )
        }
        if (listed.outcome == ListedOutcome.MOVED_TO_FAILED && write is DtfInvoiceCostWrite.Completed) {
            logger.warn(
                message = "Moved DTF carrier invoice to failed/ with unresolved charges",
                metadata = CustomLogDetails.metadata(
                    objectMetadata(result) + mapOf(
                        "lastModified" to result.lastModified.toString(),
                        "chargesNoMatchingShipment" to write.chargesNoMatchingShipment,
                        "chargesMatchedMultipleShipments" to write.chargesMatchedMultipleShipments,
                        "chargesMatchedUnexpectedCarrier" to write.chargesMatchedUnexpectedCarrier,
                        "chargesMatchedNonSwf" to write.chargesMatchedNonSwf,
                    ),
                ),
            )
        }
        logParsedFile(result, listed)
    }

    private fun logParsedCharge(result: Parsed, charge: DtfCarrierInvoiceCharge) {
        logger.info(
            message = "Parsed DTF carrier invoice charge",
            metadata = CustomLogDetails.metadata(
                objectMetadata(result) + mapOf(
                    "carrierInvoiceId" to charge.carrierInvoiceId,
                    "invoiceDate" to charge.invoiceDate.toString(),
                    "trackingCode" to charge.trackingCode,
                    "accountNumber" to charge.accountNumber,
                    "netChargeAmount" to charge.netChargeAmount.toPlainString(),
                    "invoiceCurrency" to charge.invoiceCurrency.code,
                ),
            ),
        )
    }

    private fun logIncompleteChargeBreakdown(result: Parsed, charge: DtfCarrierInvoiceCharge) {
        val incompleteBreakdown = charge.breakdown as? DtfInvoiceChargeBreakdown.Incomplete ?: return
        logger.warn(
            message = "DTF carrier invoice charge breakdown is incomplete",
            metadata = CustomLogDetails.metadata(
                objectMetadata(result) + mapOf(
                    "carrierInvoiceId" to charge.carrierInvoiceId,
                    "trackingCode" to charge.trackingCode,
                    "outcome" to incompleteBreakdown.outcome.name,
                    "netChargeAmount" to charge.netChargeAmount.toPlainString(),
                    "gapAmount" to incompleteBreakdown.gapMinor?.let { charge.amountFromMinorUnits(it).toPlainString() }.orEmpty(),
                    "invoiceCurrency" to charge.invoiceCurrency.code,
                    "rowNumbers" to incompleteBreakdown.rows.joinToString { it.rowNumber.toString() },
                    "chargeComponents" to incompleteBreakdown.rows.joinToString("; ") { row ->
                        val components = row.components.joinToString { charge.formatChargeComponent(it) }
                        "row ${row.rowNumber}: ${components.ifEmpty { "no charge components" }}"
                    },
                    "malformedChargeComponents" to incompleteBreakdown.rows.flatMap { row ->
                        row.malformedComponents.map { "row ${row.rowNumber}: $it" }
                    }.joinToString("; "),
                ),
            ),
        )
    }

    private fun logRejectedRow(result: Parsed, rejected: DtfInvoiceRowIssue.Rejected) {
        logger.warn(
            message = "Rejected DTF carrier invoice row",
            metadata = CustomLogDetails.metadata(
                objectMetadata(result) + mapOf(
                    "rowNumber" to rejected.rowNumber,
                    "reasons" to rejected.failureReasons.joinToString(),
                    "carrierInvoiceId" to rejected.chargeKey?.carrierInvoiceId.orEmpty(),
                    "trackingCode" to rejected.chargeKey?.trackingCode.orEmpty(),
                ),
            ),
        )
    }

    /**
     * One line per object rather than per row: the account number repeats on every row of a file, and when a carrier
     * re-bills under a new number every row skips, so the object otherwise logs as a clean success with zero charges
     * and nothing anywhere names the account that would need allowlisting.
     *
     * Info rather than warn: an account outside the allowlist is ordinary for a shared prefix, and
     * `row.processed{SKIPPED_ACCOUNT_NOT_ALLOWED}` is what carries the alerting signal. This line exists to name the
     * account once a human is already looking.
     */
    private fun logUnrecognizedAccountNumbers(result: Parsed) {
        val rowCountsByAccountNumber = result.parse.skipped
            .filter { it.reason == DtfInvoiceRowSkipReason.ACCOUNT_NOT_ALLOWED }
            .mapNotNull { it.observedAccountNumber }
            .groupingBy { it }
            .eachCount()
            .toSortedMap()
        if (rowCountsByAccountNumber.isEmpty()) return

        logger.info(
            message = "DTF carrier invoice rows were skipped for an unrecognized billing account",
            metadata = CustomLogDetails.metadata(
                objectMetadata(result) + mapOf(
                    "observedAccountNumbers" to rowCountsByAccountNumber.keys.joinToString(),
                    "rowCountsByAccountNumber" to rowCountsByAccountNumber.entries
                        .joinToString { "${it.key}=${it.value}" },
                ),
            ),
        )
    }

    private fun logUnmappedChargeCodes(result: Parsed) {
        val linesByChargeCodeKey = result.parse.charges
            .flatMap { charge -> charge.unmappedChargeComponents().map { UnmappedChargeLine(charge, it) } }
            .groupBy { chargeCodeKey(it.component) }
        for ((chargeCodeKey, lines) in linesByChargeCodeKey) {
            val sample = lines.first()
            logger.warn(
                message = "DTF carrier invoice charge code is unmapped",
                metadata = CustomLogDetails.metadata(
                    objectMetadata(result) + mapOf(
                        "chargeCodeKey" to chargeCodeKey,
                        "chargeCode" to sample.component.code.orEmpty(),
                        "chargeName" to sample.component.name,
                        "chargeCount" to lines.map { it.charge }.distinct().size,
                        "amounts" to formatTotalsByCurrency(lines),
                        "sampleCarrierInvoiceId" to sample.charge.carrierInvoiceId,
                        "sampleTrackingCode" to sample.charge.trackingCode,
                    ),
                ),
            )
        }
    }

    private fun chargeCodeKey(component: DtfInvoiceChargeComponent): String =
        "${feed.invoiceFormat.name} ${component.mappingKey}"
            .lowercase()
            .replace(CHARGE_CODE_KEY_SEPARATORS, "-")
            .trim('-')

    private fun logDiscardedGroup(result: Parsed, discardedGroup: DtfInvoiceDiscardedGroup) {
        logger.warn(
            message = "Discarded DTF carrier invoice charge",
            metadata = CustomLogDetails.metadata(
                objectMetadata(result) + mapOf(
                    "carrierInvoiceId" to discardedGroup.chargeKey.carrierInvoiceId,
                    "trackingCode" to discardedGroup.chargeKey.trackingCode,
                    "rowNumbers" to discardedGroup.rowNumbers.joinToString(),
                ) + discardedGroup.discardReasonMetadata(),
            ),
        )
    }

    private fun logParsedFile(result: Parsed, listed: ListedObject) {
        val parse = result.parse
        val charges = parse.charges
        logger.info(
            message = "Parsed DTF carrier invoice file",
            metadata = CustomLogDetails.metadata(
                objectMetadata(result) + mapOf(
                    "sizeBytes" to result.sizeBytes,
                    "lastModified" to result.lastModified.toString(),
                    "moveOutcome" to listed.outcome.name,
                    "retainedReason" to listed.reason?.name.orEmpty(),
                    "rowsParsed" to parse.rowsParsed,
                    "rowsSkipped" to parse.skipped.size,
                    "rowsRejected" to parse.rejected.size,
                    "rowsRejectedUnattributable" to parse.rejected.count { it.chargeKey == null },
                    "chargesParsed" to charges.size,
                    "chargesDiscarded" to parse.discardedGroups.size,
                    "skipReasonCounts" to skipReasonCounts(parse),
                    "accountNumbers" to charges.mapTo(sortedSetOf()) { it.accountNumber }.joinToString(),
                    "distinctCarrierInvoiceIds" to charges.mapTo(mutableSetOf()) { it.carrierInvoiceId }.size,
                    "minInvoiceDate" to (charges.minOfOrNull { it.invoiceDate }?.toString() ?: ""),
                    "maxInvoiceDate" to (charges.maxOfOrNull { it.invoiceDate }?.toString() ?: ""),
                ),
            ),
        )
    }

    private fun objectMetadata(result: DtfInvoiceObjectResult): Map<String, Any> =
        feedMetadata() + mapOf("key" to result.key)
}

private class DtfInvoiceFeedSummary {
    var objectsListed = 0
    var objectsFetched = 0
    var objectsFailed = 0
    var objectsWithUnrecognizedLayout = 0
    var objectsMovedToProcessed = 0
    var objectsMovedToFailed = 0
    var objectsMoveFailed = 0
    var rowsParsed = 0
    var rowsSkipped = 0
    var rowsRejected = 0
    var chargesParsed = 0
    var chargesDiscarded = 0

    fun add(result: DtfInvoiceObjectResult) {
        objectsListed++
        when (result) {
            is Failed -> objectsFailed++
            is UnrecognizedLayout -> objectsWithUnrecognizedLayout++
            is Parsed -> {
                objectsFetched++
                when (val moveOutcome = result.moveOutcome) {
                    is DtfInvoiceMoveOutcome.Moved -> when (moveOutcome.destination) {
                        DtfInvoiceMoveDestination.PROCESSED -> objectsMovedToProcessed++
                        DtfInvoiceMoveDestination.FAILED -> objectsMovedToFailed++
                    }
                    is DtfInvoiceMoveOutcome.MoveFailed -> objectsMoveFailed++
                    is DtfInvoiceMoveOutcome.Retained -> Unit
                }
                rowsParsed += result.parse.rowsParsed
                rowsSkipped += result.parse.skipped.size
                rowsRejected += result.parse.rejected.size
                chargesParsed += result.parse.charges.size
                chargesDiscarded += result.parse.discardedGroups.size
            }
        }
    }
}

private data class ListedObject(val outcome: ListedOutcome, val reason: DtfInvoiceRetainedReason? = null)

private fun listedOutcome(result: DtfInvoiceObjectResult): ListedObject = when (result) {
    is Parsed -> when (val moveOutcome = result.moveOutcome) {
        is DtfInvoiceMoveOutcome.Moved -> when (moveOutcome.destination) {
            DtfInvoiceMoveDestination.PROCESSED -> ListedObject(ListedOutcome.PROCESSED)
            DtfInvoiceMoveDestination.FAILED -> ListedObject(ListedOutcome.MOVED_TO_FAILED)
        }
        is DtfInvoiceMoveOutcome.MoveFailed -> ListedObject(ListedOutcome.MOVE_FAILED)
        is DtfInvoiceMoveOutcome.Retained -> ListedObject(ListedOutcome.RETAINED, moveOutcome.reason)
    }
    is UnrecognizedLayout -> ListedObject(ListedOutcome.RETAINED, DtfInvoiceRetainedReason.UNRECOGNIZED_LAYOUT)
    is Failed -> ListedObject(ListedOutcome.RETAINED, result.stage.retainedReason())
}

private fun DtfInvoiceObjectFailureStage.retainedReason(): DtfInvoiceRetainedReason = when (this) {
    DtfInvoiceObjectFailureStage.FETCH -> DtfInvoiceRetainedReason.FETCH_FAILED
    DtfInvoiceObjectFailureStage.PARSE -> DtfInvoiceRetainedReason.PARSE_FAILED
}

private fun DtfInvoiceObjectFailureStage.metricOutcome(): ObjectOutcome = when (this) {
    DtfInvoiceObjectFailureStage.FETCH -> ObjectOutcome.FETCH_FAILED
    DtfInvoiceObjectFailureStage.PARSE -> ObjectOutcome.PARSE_FAILED
}

private fun DtfInvoiceDiscardedGroup.discardReasonMetadata(): Map<String, String> = buildMap {
    put("reasons", discardReasons.joinToString { it.metricReason().name })
    for (reason in discardReasons) {
        when (reason) {
            is DtfInvoiceDiscardReason.RowRejected -> put("rejectedRowNumbers", reason.rejectedRowNumbers.joinToString())
            is DtfInvoiceDiscardReason.MixedCurrency ->
                put("currencies", reason.currencies.mapTo(sortedSetOf()) { it.code }.joinToString())
            is DtfInvoiceDiscardReason.MixedInvoiceDate ->
                put("invoiceDates", reason.invoiceDates.mapTo(sortedSetOf()) { it.toString() }.joinToString())
            is DtfInvoiceDiscardReason.MixedAccountNumber ->
                put("accountNumbers", reason.accountNumbers.toSortedSet().joinToString())
            DtfInvoiceDiscardReason.AmountOverflow -> Unit
        }
    }
}

private fun DtfInvoiceDiscardReason.metricReason(): MetricDiscardReason = when (this) {
    is DtfInvoiceDiscardReason.RowRejected -> MetricDiscardReason.BAD_INVOICE_DATA
    is DtfInvoiceDiscardReason.MixedCurrency -> MetricDiscardReason.MIXED_CURRENCY
    is DtfInvoiceDiscardReason.MixedInvoiceDate -> MetricDiscardReason.MIXED_INVOICE_DATE
    is DtfInvoiceDiscardReason.MixedAccountNumber -> MetricDiscardReason.MIXED_ACCOUNT_NUMBER
    DtfInvoiceDiscardReason.AmountOverflow -> MetricDiscardReason.AMOUNT_OVERFLOW
}

private fun DtfInvoiceChargeBreakdown.metricOutcome(): ChargeBreakdownOutcome? = when (this) {
    DtfInvoiceChargeBreakdown.NotComputed -> null
    is DtfInvoiceChargeBreakdown.Complete -> ChargeBreakdownOutcome.COMPLETE
    is DtfInvoiceChargeBreakdown.Incomplete -> when (outcome) {
        DtfInvoiceChargeBreakdown.Incomplete.Outcome.UNCLASSIFIED -> ChargeBreakdownOutcome.UNCLASSIFIED
        DtfInvoiceChargeBreakdown.Incomplete.Outcome.LINE_ITEMS_MISMATCH -> ChargeBreakdownOutcome.LINE_ITEMS_MISMATCH
        DtfInvoiceChargeBreakdown.Incomplete.Outcome.MALFORMED_COMPONENT -> ChargeBreakdownOutcome.MALFORMED_COMPONENT
    }
}

private data class UnmappedChargeLine(val charge: DtfCarrierInvoiceCharge, val component: DtfInvoiceChargeComponent)

private fun DtfCarrierInvoiceCharge.unmappedChargeComponents(): List<DtfInvoiceChargeComponent> {
    val incompleteBreakdown = breakdown as? DtfInvoiceChargeBreakdown.Incomplete ?: return listOf()
    return incompleteBreakdown.rows.flatMap { it.components }.filter { it.isUnclassified }
}

private fun formatTotalsByCurrency(lines: List<UnmappedChargeLine>): String =
    lines.groupBy({ it.charge.invoiceCurrency }, { it.component.amountMinor }).entries.joinToString { (currency, amountsMinor) ->
        val total = amountsMinor.sumExactOrNull()?.let { JodaMoney.ofMinor(currency, it).amount.toPlainString() }
        listOfNotNull(total, currency.code).joinToString(" ")
    }

private fun DtfCarrierInvoiceCharge.formatChargeComponent(component: DtfInvoiceChargeComponent): String {
    val label = listOfNotNull(component.code, component.name).joinToString(" ")
    return "$label = ${amountFromMinorUnits(component.amountMinor).toPlainString()} ${component.category.label}"
}

private fun DtfInvoiceRowRejectionReason.metricReason(): MetricRejectionReason = when (this) {
    DtfInvoiceRowRejectionReason.BLANK -> MetricRejectionReason.BLANK
    DtfInvoiceRowRejectionReason.INVALID_DATE -> MetricRejectionReason.INVALID_DATE
    DtfInvoiceRowRejectionReason.INVALID_CURRENCY -> MetricRejectionReason.INVALID_CURRENCY
    DtfInvoiceRowRejectionReason.INVALID_AMOUNT -> MetricRejectionReason.INVALID_AMOUNT
    DtfInvoiceRowRejectionReason.INVALID_TRACKING_CODE -> MetricRejectionReason.INVALID_TRACKING_CODE
}

private fun DtfInvoiceRowSkipReason.metricOutcome(): RowOutcome = when (this) {
    DtfInvoiceRowSkipReason.NON_SHIPMENT_LINE_TYPE -> RowOutcome.SKIPPED_NON_SHIPMENT
    DtfInvoiceRowSkipReason.NO_AMOUNT_DUE -> RowOutcome.SKIPPED_NO_AMOUNT_DUE
    DtfInvoiceRowSkipReason.ACCOUNT_MISSING -> RowOutcome.SKIPPED_ACCOUNT_MISSING
    DtfInvoiceRowSkipReason.ACCOUNT_NOT_ALLOWED -> RowOutcome.SKIPPED_ACCOUNT_NOT_ALLOWED
}

private fun skipReasonCounts(parse: DtfInvoiceFileParse.Parsed): String =
    parse.skipped
        .groupingBy { it.reason.name }
        .eachCount()
        .toSortedMap()
        .entries
        .joinToString { "${it.key}=${it.value}" }
