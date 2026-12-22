package com.faire.shipping.dtf_invoices.service

import com.faire.shipping.dtf_invoices.service.DtfInvoiceMoveDestination.FAILED
import com.faire.shipping.dtf_invoices.service.DtfInvoiceMoveDestination.PROCESSED
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRetainedReason.DISCARDED_CHARGES
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRetainedReason.INCOMPLETE_BREAKDOWNS
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRetainedReason.PERSISTENCE_DISABLED
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRetainedReason.PERSIST_FAILED
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRetainedReason.REJECTED_ROWS
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRetainedReason.UNRESOLVED_CHARGES

/**
 * Decides whether a parsed invoice object is fully accounted for and can move under its feed's `processed/` prefix.
 *
 * Skipped rows, an empty object and charges whose shipment already has a stored cost are intentional, so they do not
 * hold it back. A rejected row, a discarded group or a charge with an incomplete breakdown is a charge lost to a parsing
 * gap, so the object stays until a fix lets a later run pick it up; that takes precedence over unresolved charges. Unresolved or
 * carrier-mismatched charges keep it only until `retryWindowElapsed`, after which those charges are given up on and
 * the object moves under `failed/` instead.
 *
 * While the feed is PARSE_ONLY nothing was resolved or written, so the object stays in place whatever its age,
 * retained for its parsing gap if it has one so that the gap reports the same way whether or not costs are stored.
 * The window is still measured from the object's `lastModified`, so an object that is already older than it when the
 * feed is ENABLED gets one resolution pass and moves under `failed/` if charges remain unresolved. That
 * loses nothing the steady state would have kept: a later lookup sees every shipment an earlier one would have, and
 * the steady state would have given up on the same charges when the window first elapsed.
 */
internal object DtfInvoiceMoveDecider {
    fun decide(
        parse: DtfInvoiceFileParse.Parsed,
        write: DtfInvoiceCostWrite,
        retryWindowElapsed: Boolean,
    ): DtfInvoiceMoveDecision {
        val reason = when (write) {
            DtfInvoiceCostWrite.PersistenceDisabled -> parsingGap(parse) ?: PERSISTENCE_DISABLED
            is DtfInvoiceCostWrite.Failed -> PERSIST_FAILED
            is DtfInvoiceCostWrite.Completed -> parsingGap(parse) ?: when {
                write.chargesUnresolved > 0 ->
                    if (retryWindowElapsed) return DtfInvoiceMoveDecision.Move(FAILED) else UNRESOLVED_CHARGES
                else -> return DtfInvoiceMoveDecision.Move(PROCESSED)
            }
        }
        return DtfInvoiceMoveDecision.Retain(reason)
    }

    private fun parsingGap(parse: DtfInvoiceFileParse.Parsed): DtfInvoiceRetainedReason? = when {
        parse.rejected.isNotEmpty() -> REJECTED_ROWS
        parse.discardedGroups.isNotEmpty() -> DISCARDED_CHARGES
        parse.charges.any { it.breakdown is DtfInvoiceChargeBreakdown.Incomplete } -> INCOMPLETE_BREAKDOWNS
        else -> null
    }
}

internal sealed interface DtfInvoiceMoveDecision {
    data class Move(val destination: DtfInvoiceMoveDestination) : DtfInvoiceMoveDecision

    data class Retain(val reason: DtfInvoiceRetainedReason) : DtfInvoiceMoveDecision
}

internal enum class DtfInvoiceMoveDestination {
    PROCESSED,
    FAILED,
}

internal enum class DtfInvoiceRetainedReason {
    FETCH_FAILED,
    PARSE_FAILED,
    UNRECOGNIZED_LAYOUT,
    PERSISTENCE_DISABLED,
    PERSIST_FAILED,
    REJECTED_ROWS,
    DISCARDED_CHARGES,
    INCOMPLETE_BREAKDOWNS,
    UNRESOLVED_CHARGES,
}
