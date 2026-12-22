package com.faire.shipping.dtf_invoices.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeBreakdown.Complete
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeBreakdown.Incomplete
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeBreakdown.NotComputed
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Duty
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Fee
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Tax
import com.faire.shipping.dtf_invoices.service.DtfInvoiceDiscardReason.AmountOverflow
import com.faire.shipping.dtf_invoices.service.DtfInvoiceDiscardReason.MixedAccountNumber
import com.faire.shipping.dtf_invoices.service.DtfInvoiceDiscardReason.MixedCurrency
import com.faire.shipping.dtf_invoices.service.DtfInvoiceDiscardReason.MixedInvoiceDate
import com.faire.shipping.dtf_invoices.service.DtfInvoiceDiscardReason.RowRejected
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.DHL_DUTY_INVOICES
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.UPS_EDI
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.LocalDate
import org.junit.jupiter.api.Test
import java.math.BigDecimal

@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceChargeCollapserTest {
    @Test
    fun `rows sharing invoice and tracking collapse to the summed charge`() {
        val result = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = DHL_DUTY_INVOICES,
            invoiceRows = listOf(
                chargeRow(carrierInvoiceId = "INV-1", trackingCode = "T-1", amountMinor = 1000L, rowNumber = 2),
                chargeRow(carrierInvoiceId = "INV-1", trackingCode = "T-1", amountMinor = 1685L, rowNumber = 3),
                chargeRow(carrierInvoiceId = "INV-1", trackingCode = "T-1", amountMinor = 1938L, rowNumber = 4),
            ),
            rejected = listOf(),
        )

        assertThat(result.discardedGroups).isEmpty()
        assertThat(result.charges).hasSize(1)
        with(result.charges.single()) {
            assertThat(feed).isEqualTo(DHL_DUTY_INVOICES)
            assertThat(carrierInvoiceId).isEqualTo("INV-1")
            assertThat(trackingCode).isEqualTo("T-1")
            assertThat(netChargeAmount).isEqualByComparingTo(BigDecimal("46.23"))
            assertThat(invoiceCurrency).isEqualTo(CurrencyUnit.USD)
        }
    }

    @Test
    fun `two tracking codes stay two charges`() {
        val result = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = DHL_DUTY_INVOICES,
            invoiceRows = listOf(
                chargeRow(carrierInvoiceId = "INV-1", trackingCode = "T-1", amountMinor = 100L, rowNumber = 2),
                chargeRow(carrierInvoiceId = "INV-1", trackingCode = "T-2", amountMinor = 200L, rowNumber = 3),
            ),
            rejected = listOf(),
        )

        assertThat(result.charges.map { it.trackingCode }).containsExactly("T-1", "T-2")
        assertThat(result.charges.map { it.netChargeAmount }).containsExactly(
            BigDecimal("1.00"),
            BigDecimal("2.00"),
        )
    }

    @Test
    fun `a single row collapses to itself`() {
        val row = chargeRow(carrierInvoiceId = "INV-1", trackingCode = "T-1", amountMinor = 1336L, rowNumber = 2)

        val result = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = DHL_DUTY_INVOICES,
            invoiceRows = listOf(row),
            rejected = listOf(),
        )

        assertThat(result.charges.single().netChargeAmount).isEqualByComparingTo(BigDecimal("13.36"))
        assertThat(result.charges.single().invoiceDate).isEqualTo(row.invoiceDate)
    }

    @Test
    fun `a zero-decimal currency group sums in its own minor units`() {
        val result = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = DHL_DUTY_INVOICES,
            invoiceRows = listOf(
                chargeRow("INV-1", "T-1", 1685L, currency = CurrencyUnit.JPY, rowNumber = 2),
                chargeRow("INV-1", "T-1", 15L, currency = CurrencyUnit.JPY, rowNumber = 3),
            ),
            rejected = listOf(),
        )

        with(result.charges.single()) {
            assertThat(netChargeAmountMinor).isEqualTo(1700L)
            assertThat(netChargeAmount).isEqualByComparingTo(BigDecimal("1700"))
            assertThat(invoiceCurrency).isEqualTo(CurrencyUnit.JPY)
        }
    }

    @Test
    fun `a group whose sum overflows minor units is discarded without failing the rest of the file`() {
        val result = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = DHL_DUTY_INVOICES,
            invoiceRows = listOf(
                chargeRow("INV-1", "T-1", Long.MAX_VALUE, rowNumber = 2),
                chargeRow("INV-1", "T-1", 1L, rowNumber = 3),
                chargeRow("INV-1", "T-2", 200L, rowNumber = 4),
            ),
            rejected = listOf(),
        )

        with(result.discardedGroups.single()) {
            assertThat(chargeKey).isEqualTo(DtfInvoiceChargeKey("INV-1", "T-1"))
            assertThat(rowNumbers).containsExactly(2, 3)
            assertThat(discardReasons).containsExactly(AmountOverflow)
        }
        assertThat(result.charges.map { it.trackingCode }).containsExactly("T-2")
    }

    @Test
    fun `an overflowing group records the overflow alongside its other discard reasons`() {
        val result = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = DHL_DUTY_INVOICES,
            invoiceRows = listOf(
                chargeRow("INV-1", "T-1", Long.MAX_VALUE, invoiceDate = LocalDate(2026, 7, 21), rowNumber = 2),
                chargeRow("INV-1", "T-1", 1L, invoiceDate = LocalDate(2026, 7, 22), rowNumber = 3),
            ),
            rejected = listOf(),
        )

        assertThat(result.discardedGroups.single().discardReasons).containsExactly(
            MixedInvoiceDate(setOf(LocalDate(2026, 7, 21), LocalDate(2026, 7, 22))),
            AmountOverflow,
        )
    }

    @Test
    fun `the same tracking code under two invoice numbers stays two charges`() {
        val result = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = DHL_DUTY_INVOICES,
            invoiceRows = listOf(
                chargeRow(carrierInvoiceId = "INV-1", trackingCode = "T-1", amountMinor = 100L, rowNumber = 2),
                chargeRow(carrierInvoiceId = "INV-2", trackingCode = "T-1", amountMinor = 200L, rowNumber = 3),
            ),
            rejected = listOf(),
        )

        assertThat(result.charges.map { it.carrierInvoiceId }).containsExactly("INV-1", "INV-2")
    }

    @Test
    fun `interleaved rows for two keys still collapse correctly`() {
        val result = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = DHL_DUTY_INVOICES,
            invoiceRows = listOf(
                chargeRow(carrierInvoiceId = "INV-1", trackingCode = "T-1", amountMinor = 100L, rowNumber = 2),
                chargeRow(carrierInvoiceId = "INV-1", trackingCode = "T-2", amountMinor = 200L, rowNumber = 3),
                chargeRow(carrierInvoiceId = "INV-1", trackingCode = "T-1", amountMinor = 300L, rowNumber = 4),
            ),
            rejected = listOf(),
        )

        val byTracking = result.charges.associateBy { it.trackingCode }
        assertThat(byTracking.getValue("T-1").netChargeAmount).isEqualByComparingTo(BigDecimal("4.00"))
        assertThat(byTracking.getValue("T-2").netChargeAmount).isEqualByComparingTo(BigDecimal("2.00"))
    }

    @Test
    fun `mixed currencies discard the group and emit no charge`() {
        val result = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = DHL_DUTY_INVOICES,
            invoiceRows = listOf(
                chargeRow(
                    carrierInvoiceId = "INV-1",
                    trackingCode = "T-1",
                    amountMinor = 100L,
                    currency = CurrencyUnit.USD,
                    rowNumber = 2,
                ),
                chargeRow(
                    carrierInvoiceId = "INV-1",
                    trackingCode = "T-1",
                    amountMinor = 200L,
                    currency = CurrencyUnit.GBP,
                    rowNumber = 3,
                ),
            ),
            rejected = listOf(),
        )

        assertThat(result.charges).isEmpty()
        with(result.discardedGroups.single()) {
            assertThat(chargeKey).isEqualTo(DtfInvoiceChargeKey("INV-1", "T-1"))
            assertThat(rowNumbers).containsExactly(2, 3)
            assertThat(discardReasons).containsExactly(MixedCurrency(setOf(CurrencyUnit.USD, CurrencyUnit.GBP)))
        }
    }

    @Test
    fun `a rejected row carrying a charge key discards that whole group`() {
        val result = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = DHL_DUTY_INVOICES,
            invoiceRows = listOf(
                chargeRow(carrierInvoiceId = "INV-1", trackingCode = "T-1", amountMinor = 1000L, rowNumber = 2),
                chargeRow(carrierInvoiceId = "INV-1", trackingCode = "T-1", amountMinor = 2000L, rowNumber = 4),
            ),
            rejected = listOf(
                DtfInvoiceRowIssue.Rejected(
                    rowNumber = 3,
                    failureReasons = listOf("Total amount (incl. VAT) is not a valid amount: 'x'"),
                    rejectionReasons = setOf(DtfInvoiceRowRejectionReason.INVALID_AMOUNT),
                    chargeKey = DtfInvoiceChargeKey("INV-1", "T-1"),
                ),
            ),
        )

        assertThat(result.charges).isEmpty()
        with(result.discardedGroups.single()) {
            assertThat(chargeKey).isEqualTo(DtfInvoiceChargeKey("INV-1", "T-1"))
            assertThat(rowNumbers).containsExactly(2, 4, 3)
            assertThat(discardReasons).containsExactly(RowRejected(listOf(3)))
        }
    }

    @Test
    fun `a rejected row with a null charge key discards nothing`() {
        val result = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = DHL_DUTY_INVOICES,
            invoiceRows = listOf(
                chargeRow(carrierInvoiceId = "INV-1", trackingCode = "T-1", amountMinor = 1000L, rowNumber = 2),
                chargeRow(carrierInvoiceId = "INV-2", trackingCode = "T-2", amountMinor = 2000L, rowNumber = 4),
            ),
            rejected = listOf(
                DtfInvoiceRowIssue.Rejected(
                    rowNumber = 3,
                    failureReasons = listOf("Invoice Number is blank"),
                    rejectionReasons = setOf(DtfInvoiceRowRejectionReason.BLANK),
                    chargeKey = null,
                ),
            ),
        )

        assertThat(result.discardedGroups).isEmpty()
        assertThat(result.charges.map { it.trackingCode }).containsExactly("T-1", "T-2")
    }

    @Test
    fun `a group whose only row was rejected produces no discarded-group entry`() {
        val result = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = DHL_DUTY_INVOICES,
            invoiceRows = listOf(),
            rejected = listOf(
                DtfInvoiceRowIssue.Rejected(
                    rowNumber = 2,
                    failureReasons = listOf("Currency is blank"),
                    rejectionReasons = setOf(DtfInvoiceRowRejectionReason.BLANK),
                    chargeKey = DtfInvoiceChargeKey("INV-1", "T-1"),
                ),
            ),
        )

        assertThat(result.charges).isEmpty()
        assertThat(result.discardedGroups).isEmpty()
    }

    @Test
    fun `mixed invoice dates discard the group and emit no charge`() {
        val result = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = DHL_DUTY_INVOICES,
            invoiceRows = listOf(
                chargeRow("INV-1", "T-1", 100L, invoiceDate = LocalDate(2026, 7, 21), rowNumber = 2),
                chargeRow("INV-1", "T-1", 200L, invoiceDate = LocalDate(2026, 7, 22), rowNumber = 3),
            ),
            rejected = listOf(),
        )

        assertThat(result.charges).isEmpty()
        with(result.discardedGroups.single()) {
            assertThat(chargeKey).isEqualTo(DtfInvoiceChargeKey("INV-1", "T-1"))
            assertThat(rowNumbers).containsExactly(2, 3)
            assertThat(discardReasons).containsExactly(MixedInvoiceDate(setOf(LocalDate(2026, 7, 21), LocalDate(2026, 7, 22))))
        }
    }

    @Test
    fun `mixed account numbers discard the group and emit no charge`() {
        val result = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = DHL_DUTY_INVOICES,
            invoiceRows = listOf(
                chargeRow("INV-1", "T-1", 100L, accountNumber = "231838072", rowNumber = 2),
                chargeRow("INV-1", "T-1", 200L, accountNumber = "999999999", rowNumber = 3),
            ),
            rejected = listOf(),
        )

        assertThat(result.charges).isEmpty()
        with(result.discardedGroups.single()) {
            assertThat(chargeKey).isEqualTo(DtfInvoiceChargeKey("INV-1", "T-1"))
            assertThat(rowNumbers).containsExactly(2, 3)
            assertThat(discardReasons).containsExactly(MixedAccountNumber(setOf("231838072", "999999999")))
        }
    }

    @Test
    fun `UPS account numbers differing only in leading zeros are one account, not a conflict`() {
        val result = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = UPS_EDI,
            invoiceRows = listOf(
                chargeRow("INV-1", "T-1", 100L, accountNumber = "0000C8347A", rowNumber = 2),
                chargeRow("INV-1", "T-1", 200L, accountNumber = "C8347A", rowNumber = 3),
            ),
            rejected = listOf(),
        )

        assertThat(result.discardedGroups).isEmpty()
        with(result.charges.single()) {
            assertThat(netChargeAmount).isEqualByComparingTo(BigDecimal("3.00"))
            assertThat(accountNumber).isEqualTo("0000C8347A")
        }
    }

    @Test
    fun `a group disagreeing on currency date and account carries every disagreement`() {
        val result = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = DHL_DUTY_INVOICES,
            invoiceRows = listOf(
                chargeRow(
                    "INV-1",
                    "T-1",
                    100L,
                    currency = CurrencyUnit.USD,
                    invoiceDate = LocalDate(2026, 7, 21),
                    accountNumber = "231838072",
                    rowNumber = 2,
                ),
                chargeRow(
                    "INV-1",
                    "T-1",
                    200L,
                    currency = CurrencyUnit.GBP,
                    invoiceDate = LocalDate(2026, 7, 22),
                    accountNumber = "999999999",
                    rowNumber = 3,
                ),
            ),
            rejected = listOf(),
        )

        assertThat(result.charges).isEmpty()
        with(result.discardedGroups.single()) {
            assertThat(discardReasons).containsExactly(
                MixedCurrency(setOf(CurrencyUnit.USD, CurrencyUnit.GBP)),
                MixedInvoiceDate(setOf(LocalDate(2026, 7, 21), LocalDate(2026, 7, 22))),
                MixedAccountNumber(setOf("231838072", "999999999")),
            )
        }
    }

    @Test
    fun `a rejected row does not hide a disagreement among the rows that parsed`() {
        val result = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = DHL_DUTY_INVOICES,
            invoiceRows = listOf(
                chargeRow("INV-1", "T-1", 100L, invoiceDate = LocalDate(2026, 7, 21), rowNumber = 2),
                chargeRow("INV-1", "T-1", 200L, invoiceDate = LocalDate(2026, 7, 22), rowNumber = 3),
            ),
            rejected = listOf(
                DtfInvoiceRowIssue.Rejected(
                    rowNumber = 4,
                    failureReasons = listOf("Currency is blank"),
                    rejectionReasons = setOf(DtfInvoiceRowRejectionReason.BLANK),
                    chargeKey = DtfInvoiceChargeKey("INV-1", "T-1"),
                ),
            ),
        )

        assertThat(result.charges).isEmpty()
        with(result.discardedGroups.single()) {
            assertThat(rowNumbers).containsExactly(2, 3, 4)
            assertThat(discardReasons).containsExactly(
                RowRejected(listOf(4)),
                MixedInvoiceDate(setOf(LocalDate(2026, 7, 21), LocalDate(2026, 7, 22))),
            )
        }
    }

    @Test
    fun `a charge whose rows carry components is broken down across them`() {
        val result = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = DHL_DUTY_INVOICES,
            invoiceRows = listOf(
                chargeRow(
                    carrierInvoiceId = "INV-1",
                    trackingCode = "T-1",
                    amountMinor = 1000L,
                    rowNumber = 2,
                    chargeComponents = listOf(chargeComponent("Duty", amountMinor = 1000L, category = Duty)),
                ),
                chargeRow(
                    carrierInvoiceId = "INV-1",
                    trackingCode = "T-1",
                    amountMinor = 500L,
                    rowNumber = 3,
                    chargeComponents = listOf(
                        chargeComponent("VAT", amountMinor = 300L, category = Tax),
                        chargeComponent("Storage Fee", amountMinor = 200L, category = Fee.Standard),
                    ),
                ),
            ),
            rejected = listOf(),
        )

        assertThat(result.charges.single().breakdown).isEqualTo(
            Complete(
                duties = listOf(chargeDuty("Duty", amountMinor = 1000L)),
                taxes = listOf(chargeTax("VAT", amountMinor = 300L)),
                fees = listOf(chargeFee("Storage Fee", amountMinor = 200L)),
            ),
        )
    }

    @Test
    fun `a charge whose rows carry no components is not broken down`() {
        val result = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = DHL_DUTY_INVOICES,
            invoiceRows = listOf(chargeRow("INV-1", "T-1", 1000L, rowNumber = 2)),
            rejected = listOf(),
        )

        assertThat(result.charges.single().breakdown).isEqualTo(NotComputed)
    }

    @Test
    fun `a charge whose components do not add up is still accepted with an incomplete breakdown`() {
        val components = listOf(chargeComponent("Duty", amountMinor = 900L, category = Duty))

        val result = DtfInvoiceChargeCollapser.collapse(
            invoiceFeed = DHL_DUTY_INVOICES,
            invoiceRows = listOf(chargeRow("INV-1", "T-1", 1000L, rowNumber = 2, chargeComponents = components)),
            rejected = listOf(),
        )

        assertThat(result.discardedGroups).isEmpty()
        with(result.charges.single()) {
            assertThat(netChargeAmountMinor).isEqualTo(1000L)
            assertThat(breakdown).isEqualTo(
                Incomplete(
                    outcome = Incomplete.Outcome.LINE_ITEMS_MISMATCH,
                    rows = listOf(DtfInvoiceRowChargeComponents(rowNumber = 2, components = components)),
                    gapMinor = 100L,
                ),
            )
        }
    }

    @Test
    fun `a row's malformed charge components are carried into its charge's breakdown`() {
        val components = listOf(chargeComponent("Duty", amountMinor = 1000L, category = Duty))
        val malformedComponents = listOf("XC2 Total is blank")
        val row = chargeRow("INV-1", "T-1", 1000L, rowNumber = 2, chargeComponents = components, malformedComponents = malformedComponents)

        val result = DtfInvoiceChargeCollapser.collapse(invoiceFeed = DHL_DUTY_INVOICES, invoiceRows = listOf(row), rejected = listOf())

        assertThat(result.discardedGroups).isEmpty()
        assertThat(result.charges.single().breakdown).isEqualTo(
            Incomplete(
                outcome = Incomplete.Outcome.MALFORMED_COMPONENT,
                rows = listOf(
                    DtfInvoiceRowChargeComponents(rowNumber = 2, components = components, malformedComponents = malformedComponents),
                ),
                gapMinor = null,
            ),
        )
    }

    private fun chargeRow(
        carrierInvoiceId: String,
        trackingCode: String,
        amountMinor: Long,
        currency: CurrencyUnit = CurrencyUnit.USD,
        invoiceDate: LocalDate = LocalDate(2026, 7, 21),
        accountNumber: String = "231838072",
        rowNumber: Int,
        chargeComponents: List<DtfInvoiceChargeComponent>? = null,
        malformedComponents: List<String> = listOf(),
    ): DtfCarrierInvoiceRow {
        return DtfCarrierInvoiceRow(
            rowNumber = rowNumber,
            carrierInvoiceId = carrierInvoiceId,
            invoiceDate = invoiceDate,
            trackingCode = trackingCode,
            accountNumber = accountNumber,
            netChargeAmountMinor = amountMinor,
            invoiceCurrency = currency,
            chargeComponents = chargeComponents?.let {
                DtfInvoiceRowChargeComponents(rowNumber = rowNumber, components = it, malformedComponents = malformedComponents)
            },
        )
    }
}
