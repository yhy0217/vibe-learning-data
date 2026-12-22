package com.faire.shipping.dtf_invoices.service

internal enum class DtfInvoiceFeed(
    val invoiceFormat: DtfInvoiceFormat,
    val s3Prefix: String,
) {
    DHL_DUTY_INVOICES(
        invoiceFormat = DtfInvoiceFormat.DHL,
        s3Prefix = "files/invoices/csvs/dhl/dutyinv/",
    ),
    DHL_SFTP(
        invoiceFormat = DtfInvoiceFormat.DHL,
        s3Prefix = "files/invoices/csvs/dhl/sftp/",
    ),
    FEDEX_US_CA(
        invoiceFormat = DtfInvoiceFormat.FEDEX,
        s3Prefix = "files/invoices/csvs/fedex/us_cad/",
    ),
    UPS_EDI(
        invoiceFormat = DtfInvoiceFormat.UPS,
        s3Prefix = "files/invoices/csvs/ups/edi/",
    ),
    ;

    val processedPrefix: String
        get() = "${s3Prefix}processed/"

    val failedPrefix: String
        get() = "${s3Prefix}failed/"

    fun prefixFor(destination: DtfInvoiceMoveDestination): String = when (destination) {
        DtfInvoiceMoveDestination.PROCESSED -> processedPrefix
        DtfInvoiceMoveDestination.FAILED -> failedPrefix
    }
}
