package com.faire.shipping.dtf_invoices.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeBreakdown.Complete
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeBreakdown.Incomplete
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeBreakdown.Incomplete.Outcome
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Duty
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Fee
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Tax
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Unknown
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceChargeBreakdownCalculatorTest {
    @Test
    fun `components across rows add up to duty, tax and fee totals`() {
        val rows = listOf(
            row(2, chargeComponent("Customs Duty", amountMinor = 1250L, category = Duty)),
            row(
                3,
                chargeComponent("Original VAT", amountMinor = 2200L, category = Tax),
                chargeComponent("Disbursement Fee", code = "BRK 405", amountMinor = 882L, category = Fee.Standard),
            ),
            row(4, chargeComponent("Storage Fee", amountMinor = 118L, category = Fee.Standard)),
        )

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 4450L, rows = rows)

        assertThat(breakdown).isEqualTo(
            Complete(
                duties = listOf(chargeDuty("Customs Duty", amountMinor = 1250L)),
                taxes = listOf(chargeTax("Original VAT", amountMinor = 2200L)),
                fees = listOf(
                    chargeFee("Disbursement Fee", code = "BRK 405", amountMinor = 882L),
                    chargeFee("Storage Fee", amountMinor = 118L),
                ),
            ),
        )
    }

    @Test
    fun `a disbursement fee counts toward the fee total and is also totalled on its own`() {
        val rows = listOf(
            row(2, chargeComponent("Customs Duty", amountMinor = 1250L, category = Duty)),
            row(3, chargeComponent("Disbursement Fee", code = "BRK 405", amountMinor = 882L, category = Fee.Disbursement)),
            row(4, chargeComponent("Storage Fee", amountMinor = 118L, category = Fee.Standard)),
        )

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 2250L, rows = rows) as Complete

        assertThat(breakdown.fees).containsExactly(
            chargeFee("Disbursement Fee", code = "BRK 405", amountMinor = 882L, category = Fee.Disbursement),
            chargeFee("Storage Fee", amountMinor = 118L),
        )
        assertThat(breakdown.feesAmountMinor).isEqualTo(1000L)
        assertThat(breakdown.disbursementFeesAmountMinor).isEqualTo(882L)
    }

    @Test
    fun `fees with the same code and name are summed into one entry, in the order the invoice first lists them`() {
        val rows = listOf(
            row(
                2,
                chargeComponent("Storage Fee", amountMinor = 300L, category = Fee.Standard),
                chargeComponent("Disbursement Fee", code = "BRK 405", amountMinor = 100L, category = Fee.Standard),
            ),
            row(3, chargeComponent("Storage Fee", amountMinor = 200L, category = Fee.Standard)),
        )

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 600L, rows = rows)

        assertThat(breakdown).isEqualTo(
            Complete(
                duties = listOf(),
                taxes = listOf(),
                fees = listOf(
                    chargeFee("Storage Fee", amountMinor = 500L),
                    chargeFee("Disbursement Fee", code = "BRK 405", amountMinor = 100L),
                ),
            ),
        )
    }

    @Test
    fun `fees with the same name but different codes are separate entries`() {
        val rows = listOf(
            row(
                2,
                chargeComponent("Entry Fee", code = "BRK 410", amountMinor = 250L, category = Fee.Standard),
                chargeComponent("Entry Fee", code = "BRK 431", amountMinor = 150L, category = Fee.Standard),
            ),
        )

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 400L, rows = rows)

        assertThat((breakdown as Complete).fees).containsExactly(
            chargeFee("Entry Fee", code = "BRK 410", amountMinor = 250L),
            chargeFee("Entry Fee", code = "BRK 431", amountMinor = 150L),
        )
    }

    @Test
    fun `duties and taxes with the same code and name are summed into one line each, in the order the invoice first lists them`() {
        val rows = listOf(
            row(
                2,
                chargeComponent("Excise Tax", code = "XS", amountMinor = 100L, category = Tax),
                chargeComponent("Import Duties", code = "XX", amountMinor = 400L, category = Duty),
                chargeComponent("Import Taxes", code = "XB", amountMinor = 250L, category = Tax),
            ),
            row(
                3,
                chargeComponent("Import Duties", code = "XX", amountMinor = 600L, category = Duty),
                chargeComponent("Import Taxes", code = "XB", amountMinor = 50L, category = Tax),
            ),
        )

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 1400L, rows = rows) as Complete

        assertThat(breakdown.duties).containsExactly(chargeDuty("Import Duties", code = "XX", amountMinor = 1000L))
        assertThat(breakdown.taxes).containsExactly(
            chargeTax("Excise Tax", code = "XS", amountMinor = 100L),
            chargeTax("Import Taxes", code = "XB", amountMinor = 300L),
        )
        assertThat(breakdown.dutiesAmountMinor).isEqualTo(1000L)
        assertThat(breakdown.taxesAmountMinor).isEqualTo(400L)
    }

    @Test
    fun `duties with the same name but different codes are separate lines, and a duty or tax with no amount is kept`() {
        val rows = listOf(
            row(
                2,
                chargeComponent("Duty", code = "GOV 201", amountMinor = 700L, category = Duty),
                chargeComponent("Duty", code = "GOV 202", amountMinor = 300L, category = Duty),
                chargeComponent("Original VAT", amountMinor = 0L, category = Tax),
            ),
        )

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 1000L, rows = rows) as Complete

        assertThat(breakdown.duties).containsExactly(
            chargeDuty("Duty", code = "GOV 201", amountMinor = 700L),
            chargeDuty("Duty", code = "GOV 202", amountMinor = 300L),
        )
        assertThat(breakdown.taxes).containsExactly(chargeTax("Original VAT", amountMinor = 0L))
    }

    @Test
    fun `a duty line whose amounts overflow minor units is a mismatch with no gap`() {
        val rows = listOf(
            row(2, chargeComponent("Customs Duty", amountMinor = Long.MAX_VALUE, category = Duty)),
            row(3, chargeComponent("Duty Credit", amountMinor = -Long.MAX_VALUE, category = Duty)),
            row(4, chargeComponent("Customs Duty", amountMinor = Long.MAX_VALUE, category = Duty)),
            row(5, chargeComponent("Duty Credit", amountMinor = -Long.MAX_VALUE, category = Duty)),
        )

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 0L, rows = rows)

        assertThat(breakdown).isEqualTo(
            Incomplete(outcome = Outcome.LINE_ITEMS_MISMATCH, rows = rows, gapMinor = null),
        )
    }

    @Test
    fun `a fee with no amount is kept`() {
        val rows = listOf(
            row(
                2,
                chargeComponent("Original VAT", amountMinor = 900L, category = Tax),
                chargeComponent("Additional Tax Admin", amountMinor = 0L, category = Fee.Standard),
            ),
        )

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 900L, rows = rows)

        assertThat((breakdown as Complete).fees).containsExactly(chargeFee("Additional Tax Admin", amountMinor = 0L))
    }

    @Test
    fun `a category with no components totals zero`() {
        val rows = listOf(row(2, chargeComponent("Customs Duty", amountMinor = 500L, category = Duty)))

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 500L, rows = rows)

        assertThat(breakdown).isEqualTo(
            Complete(duties = listOf(chargeDuty("Customs Duty", amountMinor = 500L)), taxes = listOf(), fees = listOf()),
        )
    }

    @Test
    fun `a credit component is its own line and nets against the rest of its category`() {
        val rows = listOf(
            row(2, chargeComponent("Original VAT", amountMinor = 3000L, category = Tax)),
            row(3, chargeComponent("VAT Credit", amountMinor = -1000L, category = Tax)),
        )

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 2000L, rows = rows)

        assertThat(breakdown).isEqualTo(
            Complete(
                duties = listOf(),
                taxes = listOf(chargeTax("Original VAT", amountMinor = 3000L), chargeTax("VAT Credit", amountMinor = -1000L)),
                fees = listOf(),
            ),
        )
    }

    @Test
    fun `an unknown component with no amount does not stop the breakdown`() {
        val rows = listOf(
            row(
                2,
                chargeComponent("Customs Duty", amountMinor = 700L, category = Duty),
                chargeComponent("Unlisted Charge", code = "BRK 999", amountMinor = 0L, category = Unknown),
            ),
        )

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 700L, rows = rows)

        assertThat(breakdown).isEqualTo(
            Complete(duties = listOf(chargeDuty("Customs Duty", amountMinor = 700L)), taxes = listOf(), fees = listOf()),
        )
    }

    @Test
    fun `an unknown component with an amount leaves the charge unclassified by that amount`() {
        val rows = listOf(
            row(2, chargeComponent("Customs Duty", amountMinor = 700L, category = Duty)),
            row(3, chargeComponent("Unlisted Charge", code = "FF", amountMinor = 300L, category = Unknown)),
        )

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 1000L, rows = rows)

        assertThat(breakdown).isEqualTo(Incomplete(outcome = Outcome.UNCLASSIFIED, rows = rows, gapMinor = 300L))
    }

    @Test
    fun `unknown components that cancel out still leave the charge unclassified`() {
        val rows = listOf(
            row(
                2,
                chargeComponent("Customs Duty", amountMinor = 700L, category = Duty),
                chargeComponent("Unlisted Charge", amountMinor = 300L, category = Unknown),
                chargeComponent("Unlisted Credit", amountMinor = -300L, category = Unknown),
            ),
        )

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 700L, rows = rows)

        assertThat(breakdown).isEqualTo(Incomplete(outcome = Outcome.UNCLASSIFIED, rows = rows, gapMinor = 0L))
    }

    @Test
    fun `components that do not add up to the net charge are a mismatch by the difference`() {
        val rows = listOf(
            row(2, chargeComponent("Customs Duty", amountMinor = 700L, category = Duty)),
            row(3, chargeComponent("Original VAT", amountMinor = 200L, category = Tax)),
        )

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 1000L, rows = rows)

        assertThat(breakdown).isEqualTo(
            Incomplete(outcome = Outcome.LINE_ITEMS_MISMATCH, rows = rows, gapMinor = 100L),
        )
    }

    @Test
    fun `a mismatch is reported over an unknown component`() {
        val rows = listOf(
            row(2, chargeComponent("Customs Duty", amountMinor = 700L, category = Duty)),
            row(3, chargeComponent("Unlisted Charge", amountMinor = 400L, category = Unknown)),
        )

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 1000L, rows = rows)

        assertThat(breakdown).isEqualTo(
            Incomplete(outcome = Outcome.LINE_ITEMS_MISMATCH, rows = rows, gapMinor = -100L),
        )
    }

    @Test
    fun `rows with no components are a mismatch by the whole net charge`() {
        val rows = listOf(row(2), row(3))

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 1000L, rows = rows)

        assertThat(breakdown).isEqualTo(
            Incomplete(outcome = Outcome.LINE_ITEMS_MISMATCH, rows = rows, gapMinor = 1000L),
        )
    }

    @Test
    fun `a malformed charge component leaves the charge's breakdown malformed with no gap, even when the rest adds up`() {
        val rows = listOf(
            row(2, chargeComponent("Customs Duty", amountMinor = 1250L, category = Duty)),
            row(
                3,
                chargeComponent("Original VAT", amountMinor = 750L, category = Tax),
                malformedComponents = listOf("Tracking ID Charge Amount_2 is not a valid amount: 'abc'"),
            ),
        )

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 2000L, rows = rows)

        assertThat(breakdown).isEqualTo(
            Incomplete(outcome = Outcome.MALFORMED_COMPONENT, rows = rows, gapMinor = null),
        )
    }

    @Test
    fun `a malformed charge component is reported over a mismatch and an unknown component`() {
        val rows = listOf(
            row(2, chargeComponent("Unlisted", amountMinor = 300L, category = Unknown), malformedComponents = listOf("XC2 Total is blank")),
        )

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 1000L, rows = rows)

        assertThat(breakdown).isEqualTo(
            Incomplete(outcome = Outcome.MALFORMED_COMPONENT, rows = rows, gapMinor = null),
        )
    }

    @Test
    fun `components whose sum overflows minor units are a mismatch with no gap`() {
        val rows = listOf(
            row(2, chargeComponent("Customs Duty", amountMinor = Long.MAX_VALUE, category = Duty)),
            row(3, chargeComponent("Original VAT", amountMinor = 1L, category = Tax)),
        )

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 1000L, rows = rows)

        assertThat(breakdown).isEqualTo(
            Incomplete(outcome = Outcome.LINE_ITEMS_MISMATCH, rows = rows, gapMinor = null),
        )
    }

    @Test
    fun `a category total that overflows minor units is a mismatch with no gap`() {
        val rows = listOf(
            row(2, chargeComponent("Customs Duty", amountMinor = Long.MAX_VALUE, category = Duty)),
            row(3, chargeComponent("VAT Credit", amountMinor = -Long.MAX_VALUE, category = Tax)),
            row(4, chargeComponent("Customs Duty", amountMinor = Long.MAX_VALUE, category = Duty)),
            row(5, chargeComponent("VAT Credit", amountMinor = -Long.MAX_VALUE, category = Tax)),
        )

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 0L, rows = rows)

        assertThat(breakdown).isEqualTo(
            Incomplete(outcome = Outcome.LINE_ITEMS_MISMATCH, rows = rows, gapMinor = null),
        )
    }

    @Test
    fun `a fee whose entries overflow minor units is a mismatch with no gap`() {
        val rows = listOf(
            row(2, chargeComponent("Storage Fee", amountMinor = Long.MAX_VALUE, category = Fee.Standard)),
            row(3, chargeComponent("Storage Credit", amountMinor = -Long.MAX_VALUE, category = Fee.Standard)),
            row(4, chargeComponent("Storage Fee", amountMinor = Long.MAX_VALUE, category = Fee.Standard)),
            row(5, chargeComponent("Storage Credit", amountMinor = -Long.MAX_VALUE, category = Fee.Standard)),
        )

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 0L, rows = rows)

        assertThat(breakdown).isEqualTo(
            Incomplete(outcome = Outcome.LINE_ITEMS_MISMATCH, rows = rows, gapMinor = null),
        )
    }

    @Test
    fun `fees that each fit but whose total overflows minor units are a mismatch with no gap`() {
        val rows = listOf(
            row(2, chargeComponent("Storage Fee", amountMinor = Long.MAX_VALUE, category = Fee.Standard)),
            row(3, chargeComponent("Customs Duty", amountMinor = -Long.MAX_VALUE, category = Duty)),
            row(4, chargeComponent("Handling Fee", amountMinor = Long.MAX_VALUE, category = Fee.Standard)),
            row(5, chargeComponent("Original VAT", amountMinor = -Long.MAX_VALUE, category = Tax)),
        )

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = 0L, rows = rows)

        assertThat(breakdown).isEqualTo(
            Incomplete(outcome = Outcome.LINE_ITEMS_MISMATCH, rows = rows, gapMinor = null),
        )
    }

    @Test
    fun `disbursement fees whose total overflows minor units are a mismatch with no gap`() {
        val rows = listOf(
            row(2, chargeComponent("Storage Credit", amountMinor = -Long.MAX_VALUE, category = Fee.Standard)),
            row(3, chargeComponent("Disbursement Fee", code = "BRK 405", amountMinor = Long.MAX_VALUE, category = Fee.Disbursement)),
            row(4, chargeComponent("Duty Tax Paid", code = "DD", amountMinor = Long.MAX_VALUE, category = Fee.Disbursement)),
        )

        val breakdown = DtfInvoiceChargeBreakdownCalculator.calculate(netChargeAmountMinor = Long.MAX_VALUE, rows = rows)

        assertThat(breakdown).isEqualTo(
            Incomplete(outcome = Outcome.LINE_ITEMS_MISMATCH, rows = rows, gapMinor = null),
        )
    }

    private fun row(
        rowNumber: Int,
        vararg components: DtfInvoiceChargeComponent,
        malformedComponents: List<String> = listOf(),
    ): DtfInvoiceRowChargeComponents =
        DtfInvoiceRowChargeComponents(rowNumber = rowNumber, components = components.toList(), malformedComponents = malformedComponents)
}
