package com.faire.shipping.dtf_invoices.service

import com.faire.common.Token
import com.faire.common.TokenType.DTF_INVOICE_TRACKING_CODE_COST
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.shipments.DtfInvoiceCostBreakdownTotals
import com.faire.shipping.dtf_invoices.persistence.entities.DbDtfInvoiceTrackingCodeCost
import com.faire.shipping.dtf_invoices.persistence.entities.DbDtfInvoiceTrackingCodeCostChargeDetails
import com.faire.shipping.dtf_invoices.persistence.entities.DtfInvoiceCostChargeDetails
import com.faire.shipping.dtf_invoices.persistence.entities.DtfInvoiceCostDuty
import com.faire.shipping.dtf_invoices.persistence.entities.DtfInvoiceCostFee
import com.faire.shipping.dtf_invoices.persistence.entities.DtfInvoiceCostTax
import com.faire.shipping.dtf_invoices.persistence.queries.DtfInvoiceTrackingCodeCostQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private const val WRITE_CHUNK_SIZE = 250

private val logger = Logger.getLogger(ProductArea.DUTIES)

/**
 * Persists parsed DTF carrier invoice charges to the shipping service's CockroachDB, at most one cost per shipment.
 *
 * Writes are insert-if-absent: the first charge we see for a shipment is the one we keep, and every later charge for
 * that shipment is skipped without touching the stored row, so the hourly re-read of the same S3 object issues no
 * `UPDATE` and republishes no replication event. This is the product rule, not an optimization — see the feature spec.
 *
 * A charge whose breakdown was computed but came back incomplete is not stored, so its object is kept until the gap is
 * fixed and a later run stores it with a complete breakdown. Later charges in the object for the same shipment are held
 * with it, so first-wins still picks the earliest charge once the gap is fixed. A charge with no computed breakdown is
 * stored as before.
 */
@Singleton
@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceTrackingCodeCostWriter @Inject constructor(
    private val costFactory: DbDtfInvoiceTrackingCodeCost.Factory,
    private val chargeDetailsFactory: DbDtfInvoiceTrackingCodeCostChargeDetails.Factory,
    @CrdbReadWrite private val transactor: Transactor,
) {
    /**
     * [shipmentResolutionsByTrackingCode] must already be resolved by the caller, against whichever database currently
     * serves `shipments`. This writer never resolves or routes, so no `shipments` read can happen inside its
     * CockroachDB transaction. A charge whose tracking code did not resolve to a Ship With Faire shipment of the
     * invoicing carrier is counted under the reason it failed for, rather than attributed to a guess.
     */
    fun write(
        objectKey: String,
        charges: List<DtfCarrierInvoiceCharge>,
        shipmentResolutionsByTrackingCode: Map<String, DtfInvoiceShipmentResolution>,
        storeChargeBreakdowns: Boolean,
    ): DtfInvoiceCostWrite.Completed {
        val unresolvedReasons = mutableListOf<UnresolvedReason>()
        val chargesByShipment = linkedMapOf<Token<SHIPMENT>, MutableList<ResolvedCharge>>()
        val shipmentsHeldForIncompleteBreakdown = mutableSetOf<Token<SHIPMENT>>()
        var skippedIncompleteBreakdown = 0

        for (charge in charges) {
            val incompleteBreakdown = charge.breakdown is DtfInvoiceChargeBreakdown.Incomplete
            val resolution = shipmentResolutionsByTrackingCode[charge.trackingCode]
                ?: DtfInvoiceShipmentResolution.NoMatch
            val shipmentToken = when (resolution) {
                is DtfInvoiceShipmentResolution.Resolved -> resolution.shipmentToken
                is DtfInvoiceShipmentResolution.Unresolved -> {
                    if (incompleteBreakdown) {
                        skippedIncompleteBreakdown++
                        continue
                    }
                    val reason = resolution.reason()
                    unresolvedReasons.add(reason)
                    logUnresolved(objectKey, charge, reason)
                    continue
                }
            }
            if (incompleteBreakdown) {
                shipmentsHeldForIncompleteBreakdown.add(shipmentToken)
            }
            if (shipmentToken in shipmentsHeldForIncompleteBreakdown) {
                skippedIncompleteBreakdown++
                continue
            }
            val storedBreakdown = if (storeChargeBreakdowns) charge.breakdown as? DtfInvoiceChargeBreakdown.Complete else null
            chargesByShipment.getOrPut(shipmentToken) { mutableListOf() }
                .add(ResolvedCharge(charge, shipmentToken, storedBreakdown))
        }

        var inserted = 0
        var skippedDuplicateCharge = 0
        var skippedAlreadyCosted = 0
        for (chunk in chargesByShipment.values.chunked(WRITE_CHUNK_SIZE)) {
            val chunkWrite = insertAbsent(chunk)
            chunkWrite.stored.forEach { logStored(objectKey, it) }
            chunkWrite.alreadyCosted.forEach { logAlreadyCosted(objectKey, it) }
            inserted += chunkWrite.stored.size
            skippedDuplicateCharge += chunkWrite.duplicateCharges
            skippedAlreadyCosted += chunkWrite.alreadyCosted.size
        }

        val unresolvedCounts = unresolvedReasons.groupingBy { it }.eachCount()
        return DtfInvoiceCostWrite.Completed(
            inserted = inserted,
            skippedDuplicateCharge = skippedDuplicateCharge,
            skippedAlreadyCosted = skippedAlreadyCosted,
            skippedIncompleteBreakdown = skippedIncompleteBreakdown,
            chargesNoMatchingShipment = unresolvedCounts[UnresolvedReason.NO_MATCHING_SHIPMENT] ?: 0,
            chargesMatchedUnexpectedCarrier = unresolvedCounts[UnresolvedReason.MATCHED_UNEXPECTED_CARRIER] ?: 0,
            chargesMatchedMultipleShipments = unresolvedCounts[UnresolvedReason.MATCHED_MULTIPLE_SHIPMENTS] ?: 0,
            chargesMatchedNonSwf = unresolvedCounts[UnresolvedReason.MATCHED_NON_SWF] ?: 0,
        )
    }

    private fun insertAbsent(chunk: List<List<ResolvedCharge>>): ChunkWrite {
        return transactor.callPrimary { session ->
            val existing = DtfInvoiceTrackingCodeCostQueries.findByShipmentTokens(
                session,
                chunk.map { it.first().shipmentToken },
            )
            val stored = mutableListOf<StoredCharge>()
            val alreadyCosted = mutableListOf<AlreadyCostedCharge>()
            var duplicateCharges = 0
            for (shipmentCharges in chunk) {
                val first = shipmentCharges.first()
                val storedCost = existing[first.shipmentToken]
                val (winningCost, skipped) = if (storedCost == null) {
                    stored.add(StoredCharge(first, create(session, first).token))
                    first.charge.identity() to shipmentCharges.drop(1)
                } else {
                    storedCost.identity() to shipmentCharges
                }
                for (resolved in skipped) {
                    if (resolved.charge.identity() == winningCost) {
                        duplicateCharges++
                    } else {
                        alreadyCosted.add(AlreadyCostedCharge(resolved, winningCost))
                    }
                }
            }
            for (storedCharge in stored) {
                createChargeDetails(session, storedCharge)
            }
            ChunkWrite(stored = stored, duplicateCharges = duplicateCharges, alreadyCosted = alreadyCosted)
        }
    }

    private fun create(session: WriteSession, resolved: ResolvedCharge): DbDtfInvoiceTrackingCodeCost = costFactory.create(
        session = session,
        invoiceFeed = resolved.charge.feed.name,
        carrier = resolved.charge.feed.invoiceFormat.shipmentCarrier,
        carrierInvoiceId = resolved.charge.carrierInvoiceId,
        invoiceDate = resolved.charge.invoiceDate,
        trackingCode = resolved.charge.trackingCode,
        accountNumber = resolved.charge.accountNumber,
        netChargeAmountMinor = resolved.charge.netChargeAmountMinor,
        invoiceCurrency = resolved.charge.invoiceCurrency,
        shipmentToken = resolved.shipmentToken,
        breakdownTotals = resolved.storedBreakdown?.totals(),
    )

    private fun createChargeDetails(session: WriteSession, stored: StoredCharge) {
        val breakdown = stored.resolved.storedBreakdown ?: return
        chargeDetailsFactory.create(session = session, costToken = stored.costToken, chargeDetails = breakdown.chargeDetails())
    }

    private fun logUnresolved(objectKey: String, charge: DtfCarrierInvoiceCharge, reason: UnresolvedReason) {
        logger.warn(
            message = "DTF carrier invoice charge did not resolve to a shipment",
            metadata = CustomLogDetails.metadata(chargeMetadata(objectKey, charge) + mapOf("reason" to reason.name)),
        )
    }

    private fun logStored(objectKey: String, stored: StoredCharge) {
        logger.info(
            message = "Stored DTF carrier invoice cost",
            metadata = CustomLogDetails.metadata(
                chargeMetadata(objectKey, stored.resolved.charge) + mapOf(
                    "shipmentToken" to stored.resolved.shipmentToken.id,
                    "costToken" to stored.costToken.id,
                ),
            ),
        )
    }

    private fun logAlreadyCosted(objectKey: String, alreadyCosted: AlreadyCostedCharge) {
        val storedCost = alreadyCosted.storedCost
        logger.warn(
            message = "DTF carrier invoice charge was not stored because its shipment already has a different cost",
            metadata = CustomLogDetails.metadata(
                chargeMetadata(objectKey, alreadyCosted.resolved.charge) + mapOf(
                    "shipmentToken" to alreadyCosted.resolved.shipmentToken.id,
                    "storedCarrierInvoiceId" to storedCost.carrierInvoiceId,
                    "storedTrackingCode" to storedCost.trackingCode,
                    "storedNetChargeAmountMinor" to storedCost.netChargeAmountMinor,
                    "storedInvoiceCurrency" to storedCost.invoiceCurrency.code,
                ),
            ),
        )
    }

    private data class ResolvedCharge(
        val charge: DtfCarrierInvoiceCharge,
        val shipmentToken: Token<SHIPMENT>,
        val storedBreakdown: DtfInvoiceChargeBreakdown.Complete?,
    )

    private data class StoredCharge(
        val resolved: ResolvedCharge,
        val costToken: Token<DTF_INVOICE_TRACKING_CODE_COST>,
    )

    private data class AlreadyCostedCharge(
        val resolved: ResolvedCharge,
        val storedCost: ChargeIdentity,
    )

    private data class ChunkWrite(
        val stored: List<StoredCharge>,
        val duplicateCharges: Int,
        val alreadyCosted: List<AlreadyCostedCharge>,
    )

    private data class ChargeIdentity(
        val carrierInvoiceId: String,
        val trackingCode: String,
        val netChargeAmountMinor: Long,
        val invoiceCurrency: CurrencyUnit,
    )

    private fun DtfCarrierInvoiceCharge.identity(): ChargeIdentity = ChargeIdentity(
        carrierInvoiceId = carrierInvoiceId,
        trackingCode = trackingCode,
        netChargeAmountMinor = netChargeAmountMinor,
        invoiceCurrency = invoiceCurrency,
    )

    private fun DbDtfInvoiceTrackingCodeCost.identity(): ChargeIdentity = ChargeIdentity(
        carrierInvoiceId = carrierInvoiceId,
        trackingCode = trackingCode,
        netChargeAmountMinor = netChargeAmountMinor,
        invoiceCurrency = invoiceCurrency,
    )
}

internal enum class UnresolvedReason {
    NO_MATCHING_SHIPMENT,
    MATCHED_UNEXPECTED_CARRIER,
    MATCHED_MULTIPLE_SHIPMENTS,
    MATCHED_NON_SWF,
}

private fun DtfInvoiceChargeBreakdown.Complete.totals(): DtfInvoiceCostBreakdownTotals = DtfInvoiceCostBreakdownTotals(
    dutiesAmountMinor = dutiesAmountMinor,
    taxesAmountMinor = taxesAmountMinor,
    feesAmountMinor = feesAmountMinor,
    disbursementFeesAmountMinor = disbursementFeesAmountMinor,
)

private fun DtfInvoiceChargeBreakdown.Complete.chargeDetails(): DtfInvoiceCostChargeDetails = DtfInvoiceCostChargeDetails(
    fees = fees.map { DtfInvoiceCostFee(code = it.code, name = it.name, amountMinor = it.amountMinor) },
    duties = duties.map { DtfInvoiceCostDuty(code = it.code, name = it.name, amountMinor = it.amountMinor) },
    taxes = taxes.map { DtfInvoiceCostTax(code = it.code, name = it.name, amountMinor = it.amountMinor) },
)

private fun DtfInvoiceShipmentResolution.Unresolved.reason(): UnresolvedReason = when (this) {
    DtfInvoiceShipmentResolution.NoMatch -> UnresolvedReason.NO_MATCHING_SHIPMENT
    DtfInvoiceShipmentResolution.CarrierMismatch -> UnresolvedReason.MATCHED_UNEXPECTED_CARRIER
    DtfInvoiceShipmentResolution.Ambiguous -> UnresolvedReason.MATCHED_MULTIPLE_SHIPMENTS
    DtfInvoiceShipmentResolution.NonSwf -> UnresolvedReason.MATCHED_NON_SWF
}

private fun chargeMetadata(objectKey: String, charge: DtfCarrierInvoiceCharge): Map<String, Any> = mapOf(
    "feed" to charge.feed.name,
    "carrier" to charge.feed.invoiceFormat.shipmentCarrier.name,
    "key" to objectKey,
    "carrierInvoiceId" to charge.carrierInvoiceId,
    "trackingCode" to charge.trackingCode,
    "netChargeAmount" to charge.netChargeAmount.toPlainString(),
    "invoiceCurrency" to charge.invoiceCurrency.code,
)

internal sealed interface DtfInvoiceCostWrite {
    data class Completed(
        val inserted: Int,
        val skippedDuplicateCharge: Int,
        val skippedAlreadyCosted: Int,
        val skippedIncompleteBreakdown: Int,
        val chargesNoMatchingShipment: Int,
        val chargesMatchedUnexpectedCarrier: Int,
        val chargesMatchedMultipleShipments: Int,
        val chargesMatchedNonSwf: Int,
    ) : DtfInvoiceCostWrite {
        val chargesUnresolved: Int
            get() = chargesNoMatchingShipment + chargesMatchedUnexpectedCarrier + chargesMatchedMultipleShipments +
                chargesMatchedNonSwf
    }

    data class Failed(val cause: Throwable) : DtfInvoiceCostWrite

    data object PersistenceDisabled : DtfInvoiceCostWrite
}
