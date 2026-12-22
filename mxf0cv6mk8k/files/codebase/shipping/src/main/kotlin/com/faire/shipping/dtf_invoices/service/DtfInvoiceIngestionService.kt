package com.faire.shipping.dtf_invoices.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.core.vendor.amazon.s3.S3ObjectMetadata
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.shipping.DtfInvoiceChargeBreakdownModeEnum.DtfInvoiceChargeBreakdownMode
import com.faire.settings.Settings
import com.faire.settings.StreamlinedDtfSetting.DTF_CARRIER_INVOICE_RETRY_WINDOW_HOURS
import com.faire.settings.StreamlinedDtfSetting.DTF_FEDEX_BILLING_CURRENCIES
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceIngestionService @Inject constructor(
    private val fetcher: DtfInvoiceCsvFetcher,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val costWriter: DtfInvoiceTrackingCodeCostWriter,
    private val clock: Clock,
    private val settings: Settings,
) {
    /**
     * Ingests every unprocessed object of [feed] one at a time and hands each result to [onObject] before fetching the
     * next, so an object's rows and parsed output are unreachable once [onObject] returns. Charges are resolved and
     * stored only when [persistCosts], and broken down into duties, taxes and fees unless [chargeBreakdownMode] is OFF.
     * A complete breakdown's totals and fee details are stored with its cost only when [chargeBreakdownMode] is STORE.
     * Returns the listing failure if the feed could not be listed.
     */
    fun ingestFeed(
        feed: DtfInvoiceFeed,
        persistCosts: Boolean,
        chargeBreakdownMode: DtfInvoiceChargeBreakdownMode,
        onObject: (DtfInvoiceObjectResult) -> Unit,
    ): Throwable? {
        return when (val listing = fetcher.listObjects(feed)) {
            is DtfInvoiceObjectListing.ListFailed -> listing.cause
            is DtfInvoiceObjectListing.Listed -> {
                for (metadata in listing.objects) {
                    onObject(ingestObject(feed, metadata, persistCosts, chargeBreakdownMode))
                }
                null
            }
        }
    }

    private fun ingestObject(
        feed: DtfInvoiceFeed,
        metadata: S3ObjectMetadata,
        persistCosts: Boolean,
        chargeBreakdownMode: DtfInvoiceChargeBreakdownMode,
    ): DtfInvoiceObjectResult {
        return when (val fetched = fetcher.fetchRows(feed, metadata)) {
            is DtfInvoiceFetchResult.Failure -> DtfInvoiceObjectResult.Failed(
                key = fetched.key,
                stage = DtfInvoiceObjectFailureStage.FETCH,
                cause = fetched.cause,
            )
            is DtfInvoiceFetchResult.Fetched -> parseFetched(feed, fetched, persistCosts, chargeBreakdownMode)
        }
    }

    private fun parseFetched(
        feed: DtfInvoiceFeed,
        fetched: DtfInvoiceFetchResult.Fetched,
        persistCosts: Boolean,
        chargeBreakdownMode: DtfInvoiceChargeBreakdownMode,
    ): DtfInvoiceObjectResult {
        val parse = try {
            DtfInvoiceCsvFileParser.parse(
                feed = feed,
                rows = fetched.rows,
                billingCurrencyCodesByAccountNumber = settings.get(DTF_FEDEX_BILLING_CURRENCIES),
                readChargeComponents = chargeBreakdownMode.readsChargeComponents,
            )
        } catch (e: Exception) {
            return DtfInvoiceObjectResult.Failed(
                key = fetched.key,
                stage = DtfInvoiceObjectFailureStage.PARSE,
                cause = e,
            )
        }

        return when (parse) {
            is DtfInvoiceFileParse.UnrecognizedLayout -> DtfInvoiceObjectResult.UnrecognizedLayout(
                key = fetched.key,
                mismatches = parse.mismatches,
            )
            is DtfInvoiceFileParse.Parsed -> {
                val write = if (persistCosts) {
                    persist(feed, fetched.key, parse, chargeBreakdownMode.storesChargeBreakdowns)
                } else {
                    DtfInvoiceCostWrite.PersistenceDisabled
                }
                DtfInvoiceObjectResult.Parsed(
                    key = fetched.key,
                    sizeBytes = fetched.sizeBytes,
                    lastModified = fetched.lastModified,
                    parse = parse,
                    write = write,
                    moveOutcome = resolveMoveOutcome(feed, fetched, parse, write),
                )
            }
        }
    }

    private fun resolveMoveOutcome(
        feed: DtfInvoiceFeed,
        fetched: DtfInvoiceFetchResult.Fetched,
        parse: DtfInvoiceFileParse.Parsed,
        write: DtfInvoiceCostWrite,
    ): DtfInvoiceMoveOutcome {
        val retryHours = settings.get(DTF_CARRIER_INVOICE_RETRY_WINDOW_HOURS)
        val retryWindowElapsed = fetched.lastModified < clock.currentDateTime().minusHours(retryHours)
        return when (val decision = DtfInvoiceMoveDecider.decide(parse, write, retryWindowElapsed)) {
            is DtfInvoiceMoveDecision.Retain -> DtfInvoiceMoveOutcome.Retained(decision.reason)
            is DtfInvoiceMoveDecision.Move -> when (val move = fetcher.move(feed, fetched.key, decision.destination)) {
                DtfInvoiceMoveResult.Moved -> DtfInvoiceMoveOutcome.Moved(decision.destination)
                is DtfInvoiceMoveResult.Failed -> DtfInvoiceMoveOutcome.MoveFailed(move.cause)
            }
        }
    }

    /**
     * Looks this object's tracking codes up directly in CockroachDB `shipments` on the replica (a carrier invoice bills
     * a shipment created days earlier, so replica lag cannot hide a match) and then writes the resolved costs once for
     * the object.
     *
     * Scoped to one object so peak memory stays a single object's worth, and contained so a write failure on one object
     * does not stop the rest of the run.
     */
    private fun persist(
        feed: DtfInvoiceFeed,
        objectKey: String,
        parse: DtfInvoiceFileParse.Parsed,
        storeChargeBreakdowns: Boolean,
    ): DtfInvoiceCostWrite {
        return try {
            val trackingCodes = parse.charges.map { it.trackingCode }.distinct()
            val matchesByTrackingCode = if (trackingCodes.isEmpty()) {
                mapOf()
            } else {
                val now = clock.currentDateTime()
                transactor.callReplicaReadOnly { session ->
                    ShippingShipmentQueries.findShipmentTokensByNormalizedTrackingCodes(
                        session = session,
                        normalizedTrackingCodes = trackingCodes,
                        now = now,
                    )
                }
            }
            val shipmentResolutionsByTrackingCode = DtfInvoiceShipmentResolver.resolveShipmentMatches(
                normalizedTrackingCodes = trackingCodes,
                matchesByTrackingCode = matchesByTrackingCode,
                invoiceFormat = feed.invoiceFormat,
            )
            costWriter.write(
                objectKey = objectKey,
                charges = parse.charges,
                shipmentResolutionsByTrackingCode = shipmentResolutionsByTrackingCode,
                storeChargeBreakdowns = storeChargeBreakdowns,
            )
        } catch (e: Exception) {
            DtfInvoiceCostWrite.Failed(cause = e)
        }
    }
}

internal enum class DtfInvoiceObjectFailureStage {
    FETCH,
    PARSE,
}

internal sealed interface DtfInvoiceObjectResult {
    val key: String

    data class Parsed(
        override val key: String,
        val sizeBytes: Long,
        val lastModified: DateTime,
        val parse: DtfInvoiceFileParse.Parsed,
        val write: DtfInvoiceCostWrite,
        val moveOutcome: DtfInvoiceMoveOutcome,
    ) : DtfInvoiceObjectResult

    data class UnrecognizedLayout(
        override val key: String,
        val mismatches: List<DtfInvoiceColumnMismatch>,
    ) : DtfInvoiceObjectResult

    data class Failed(
        override val key: String,
        val stage: DtfInvoiceObjectFailureStage,
        val cause: Throwable,
    ) : DtfInvoiceObjectResult
}

/**
 * A parsed object's S3 key was moved to the destination [DtfInvoiceMoveDecider] chose, failed to move, or was kept for
 * the reason it gave.
 */
internal sealed interface DtfInvoiceMoveOutcome {
    data class Moved(val destination: DtfInvoiceMoveDestination) : DtfInvoiceMoveOutcome

    data class MoveFailed(val cause: Throwable) : DtfInvoiceMoveOutcome

    data class Retained(val reason: DtfInvoiceRetainedReason) : DtfInvoiceMoveOutcome
}
