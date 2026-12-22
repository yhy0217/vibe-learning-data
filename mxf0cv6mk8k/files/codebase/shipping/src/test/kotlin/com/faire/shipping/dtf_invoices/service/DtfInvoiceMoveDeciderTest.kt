package com.faire.shipping.dtf_invoices.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.dtf_invoices.service.DtfInvoiceMoveDestination.FAILED
import com.faire.shipping.dtf_invoices.service.DtfInvoiceMoveDestination.PROCESSED
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRetainedReason.DISCARDED_CHARGES
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRetainedReason.INCOMPLETE_BREAKDOWNS
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRetainedReason.PERSISTENCE_DISABLED
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRetainedReason.PERSIST_FAILED
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRetainedReason.REJECTED_ROWS
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRetainedReason.UNRESOLVED_CHARGES
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowIssue.Rejected
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowIssue.Skipped
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.ACCOUNT_NOT_ALLOWED
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.USD
import org.joda.time.LocalDate
import org.junit.jupiter.api.Test

private val CHARGE_KEY = DtfInvoiceChargeKey(carrierInvoiceId = "260400001", trackingCode = "875384370473")
private val REJECTED_ROW = Rejected(
    rowNumber = 3,
    failureReasons = listOf("bad"),
    rejectionReasons = setOf(DtfInvoiceRowRejectionReason.BLANK),
    chargeKey = CHARGE_KEY,
)
private val MIXED_CURRENCY_GROUP = DtfInvoiceDiscardedGroup(
    chargeKey = CHARGE_KEY,
    rowNumbers = listOf(2, 3),
    discardReasons = listOf(DtfInvoiceDiscardReason.MixedCurrency(setOf(USD, CAD))),
)

private val INCOMPLETE_BREAKDOWN_CHARGE = DtfCarrierInvoiceCharge(
    feed = DtfInvoiceFeed.FEDEX_US_CA,
    carrierInvoiceId = CHARGE_KEY.carrierInvoiceId,
    invoiceDate = LocalDate(2026, 4, 1),
    trackingCode = CHARGE_KEY.trackingCode,
    accountNumber = "123456789",
    netChargeAmountMinor = 1685L,
    invoiceCurrency = USD,
    breakdown = DtfInvoiceChargeBreakdown.Incomplete(
        outcome = DtfInvoiceChargeBreakdown.Incomplete.Outcome.UNCLASSIFIED,
        rows = listOf(),
        gapMinor = 200L,
    ),
)

@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceMoveDeciderTest {
    @Test
    fun `skipped rows, no charges and charges already stored do not hold an object back`() {
        val parse = parse(skipped = listOf(Skipped(rowNumber = 2, reason = ACCOUNT_NOT_ALLOWED)))

        assertThat(decideInWindow(parse(), completed())).isEqualTo(DtfInvoiceMoveDecision.Move(PROCESSED))
        assertThat(decideInWindow(parse, completed(inserted = 1, skippedDuplicateCharge = 2)))
            .isEqualTo(DtfInvoiceMoveDecision.Move(PROCESSED))
        assertThat(decideInWindow(parse(), completed(skippedAlreadyCosted = 1)))
            .isEqualTo(DtfInvoiceMoveDecision.Move(PROCESSED))
    }

    @Test
    fun `an object whose write failed stays in place`() {
        val failed = DtfInvoiceCostWrite.Failed(IllegalStateException("crdb is down"))

        assertThat(decideInWindow(parse(), failed)).isEqualTo(retain(PERSIST_FAILED))
        assertThat(decideInWindow(parse(rejected = listOf(REJECTED_ROW)), failed)).isEqualTo(retain(PERSIST_FAILED))
    }

    @Test
    fun `nothing moves while the feed is PARSE_ONLY, however old the object is`() {
        assertThat(decideInWindow(parse(), DtfInvoiceCostWrite.PersistenceDisabled)).isEqualTo(retain(PERSISTENCE_DISABLED))
        assertThat(DtfInvoiceMoveDecider.decide(parse(), DtfInvoiceCostWrite.PersistenceDisabled, retryWindowElapsed = true))
            .isEqualTo(retain(PERSISTENCE_DISABLED))
    }

    @Test
    fun `a parsing gap is reported as the reason while the feed is PARSE_ONLY`() {
        assertThat(
            DtfInvoiceMoveDecider.decide(
                parse(rejected = listOf(REJECTED_ROW)),
                DtfInvoiceCostWrite.PersistenceDisabled,
                retryWindowElapsed = true,
            ),
        )
            .isEqualTo(retain(REJECTED_ROWS))
        assertThat(decideInWindow(parse(discardedGroups = listOf(MIXED_CURRENCY_GROUP)), DtfInvoiceCostWrite.PersistenceDisabled))
            .isEqualTo(retain(DISCARDED_CHARGES))
    }

    @Test
    fun `a rejected row or a discarded charge group keeps the object in place`() {
        val rejectedRow = Rejected(
            rowNumber = 3,
            failureReasons = listOf("bad"),
            rejectionReasons = setOf(DtfInvoiceRowRejectionReason.BLANK),
            chargeKey = null,
        )

        assertThat(decideInWindow(parse(rejected = listOf(rejectedRow)), completed())).isEqualTo(retain(REJECTED_ROWS))
        assertThat(decideInWindow(parse(discardedGroups = listOf(MIXED_CURRENCY_GROUP)), completed()))
            .isEqualTo(retain(DISCARDED_CHARGES))
    }

    @Test
    fun `a charge with an incomplete breakdown keeps the object in place even after the retry window has elapsed`() {
        val parse = parse(charges = listOf(INCOMPLETE_BREAKDOWN_CHARGE))

        assertThat(decideInWindow(parse, completed(skippedIncompleteBreakdown = 1))).isEqualTo(retain(INCOMPLETE_BREAKDOWNS))
        assertThat(
            DtfInvoiceMoveDecider.decide(
                parse,
                completed(skippedIncompleteBreakdown = 1, chargesNoMatchingShipment = 1),
                retryWindowElapsed = true,
            ),
        )
            .isEqualTo(retain(INCOMPLETE_BREAKDOWNS))
        assertThat(DtfInvoiceMoveDecider.decide(parse, DtfInvoiceCostWrite.PersistenceDisabled, retryWindowElapsed = true))
            .isEqualTo(retain(INCOMPLETE_BREAKDOWNS))
    }

    @Test
    fun `a rejected row or a discarded charge group is reported ahead of an incomplete breakdown`() {
        val charges = listOf(INCOMPLETE_BREAKDOWN_CHARGE)

        assertThat(decideInWindow(parse(charges = charges, rejected = listOf(REJECTED_ROW)), completed()))
            .isEqualTo(retain(REJECTED_ROWS))
        assertThat(decideInWindow(parse(charges = charges, discardedGroups = listOf(MIXED_CURRENCY_GROUP)), completed()))
            .isEqualTo(retain(DISCARDED_CHARGES))
    }

    @Test
    fun `unresolved and carrier-mismatched charges keep the object in place`() {
        assertThat(decideInWindow(parse(), completed(chargesNoMatchingShipment = 1))).isEqualTo(retain(UNRESOLVED_CHARGES))
        assertThat(decideInWindow(parse(), completed(chargesMatchedUnexpectedCarrier = 1))).isEqualTo(retain(UNRESOLVED_CHARGES))
        assertThat(decideInWindow(parse(), completed(chargesMatchedNonSwf = 1))).isEqualTo(retain(UNRESOLVED_CHARGES))
    }

    @Test
    fun `unresolved charges move the object under failed once the retry window has elapsed`() {
        assertThat(DtfInvoiceMoveDecider.decide(parse(), completed(chargesNoMatchingShipment = 1), retryWindowElapsed = true))
            .isEqualTo(DtfInvoiceMoveDecision.Move(FAILED))
        assertThat(DtfInvoiceMoveDecider.decide(parse(), completed(chargesMatchedUnexpectedCarrier = 1), retryWindowElapsed = true))
            .isEqualTo(DtfInvoiceMoveDecision.Move(FAILED))
        assertThat(DtfInvoiceMoveDecider.decide(parse(), completed(inserted = 1), retryWindowElapsed = true))
            .isEqualTo(DtfInvoiceMoveDecision.Move(PROCESSED))
    }

    @Test
    fun `a parsing gap keeps the object in place even after the retry window has elapsed`() {
        assertThat(
            DtfInvoiceMoveDecider.decide(
                parse(rejected = listOf(REJECTED_ROW)),
                completed(chargesNoMatchingShipment = 1),
                retryWindowElapsed = true,
            ),
        )
            .isEqualTo(retain(REJECTED_ROWS))
    }

    @Test
    fun `a parsing gap takes precedence over unresolved charges`() {
        val parse = parse(rejected = listOf(REJECTED_ROW))
        val write = completed(chargesNoMatchingShipment = 2)

        assertThat(decideInWindow(parse, write)).isEqualTo(retain(REJECTED_ROWS))
    }

    private fun decideInWindow(parse: DtfInvoiceFileParse.Parsed, write: DtfInvoiceCostWrite): DtfInvoiceMoveDecision =
        DtfInvoiceMoveDecider.decide(parse, write, retryWindowElapsed = false)

    private fun retain(reason: DtfInvoiceRetainedReason): DtfInvoiceMoveDecision.Retain = DtfInvoiceMoveDecision.Retain(reason)

    private fun parse(
        charges: List<DtfCarrierInvoiceCharge> = listOf(),
        skipped: List<Skipped> = listOf(),
        rejected: List<Rejected> = listOf(),
        discardedGroups: List<DtfInvoiceDiscardedGroup> = listOf(),
    ): DtfInvoiceFileParse.Parsed = DtfInvoiceFileParse.Parsed(
        charges = charges,
        rowsParsed = 0,
        skipped = skipped,
        rejected = rejected,
        discardedGroups = discardedGroups,
    )

    private fun completed(
        inserted: Int = 0,
        skippedDuplicateCharge: Int = 0,
        skippedAlreadyCosted: Int = 0,
        skippedIncompleteBreakdown: Int = 0,
        chargesNoMatchingShipment: Int = 0,
        chargesMatchedUnexpectedCarrier: Int = 0,
        chargesMatchedMultipleShipments: Int = 0,
        chargesMatchedNonSwf: Int = 0,
    ): DtfInvoiceCostWrite.Completed = DtfInvoiceCostWrite.Completed(
        inserted = inserted,
        skippedDuplicateCharge = skippedDuplicateCharge,
        skippedAlreadyCosted = skippedAlreadyCosted,
        skippedIncompleteBreakdown = skippedIncompleteBreakdown,
        chargesNoMatchingShipment = chargesNoMatchingShipment,
        chargesMatchedUnexpectedCarrier = chargesMatchedUnexpectedCarrier,
        chargesMatchedMultipleShipments = chargesMatchedMultipleShipments,
        chargesMatchedNonSwf = chargesMatchedNonSwf,
    )
}
