package com.faire.shipping.dtf_invoices.service

import org.joda.money.CurrencyUnit
import org.joda.time.LocalDate

internal data class DtfCarrierInvoiceRow(
    val rowNumber: Int,
    val carrierInvoiceId: String,
    val invoiceDate: LocalDate,
    val trackingCode: String,
    val accountNumber: String,
    val netChargeAmountMinor: Long,
    val invoiceCurrency: CurrencyUnit,
    val chargeComponents: DtfInvoiceRowChargeComponents? = null,
)
