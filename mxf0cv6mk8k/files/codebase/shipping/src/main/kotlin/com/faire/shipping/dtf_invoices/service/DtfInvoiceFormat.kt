package com.faire.shipping.dtf_invoices.service

import com.faire.settings.DtfBillingAccount
import com.faire.shipments.ShipmentCarrier

/**
 * How a carrier's invoices are read: who sends them, how their rows parse and how a charge is matched to a shipment.
 * Feeds that deliver the same invoices by different paths, such as [DtfInvoiceFeed.DHL_DUTY_INVOICES] and
 * [DtfInvoiceFeed.DHL_SFTP], share a format, and a carrier can have several formats. Feeds of one format are taken to
 * deliver the same invoices, so [DtfInvoiceFeedModeResolver] skips every ENABLED feed whose format has another ENABLED
 * feed.
 */
internal enum class DtfInvoiceFormat(
    val shipmentCarrier: ShipmentCarrier,
    val matchableProviders: Set<ShipmentCarrier>,
    val multipleMatchPolicy: DtfInvoiceMultipleMatchPolicy,
    val rowParser: DtfInvoiceRowParser,
) {
    DHL(
        shipmentCarrier = ShipmentCarrier.DHL_EXPRESS,
        matchableProviders = setOf(ShipmentCarrier.DHL_EXPRESS),
        multipleMatchPolicy = DtfInvoiceMultipleMatchPolicy.MOST_RECENT,
        rowParser = DhlDutyInvoiceCsvRowParser,
    ),
    FEDEX(
        shipmentCarrier = ShipmentCarrier.FEDEX,
        matchableProviders = setOf(ShipmentCarrier.FEDEX),
        multipleMatchPolicy = DtfInvoiceMultipleMatchPolicy.REQUIRE_UNIQUE,
        rowParser = FedExUsCaInvoiceCsvRowParser,
    ),
    UPS(
        shipmentCarrier = ShipmentCarrier.UPS,
        matchableProviders = ShipmentCarrier.upsFamilyCarriers,
        multipleMatchPolicy = DtfInvoiceMultipleMatchPolicy.REQUIRE_UNIQUE,
        rowParser = UpsInvoiceCsvRowParser,
    ),
    ;

    val dtfBillingAccountNumbers: Set<String>
        get() = DtfBillingAccount.entries
            .filter { it.carrier == shipmentCarrier }
            .mapTo(mutableSetOf()) { it.accountNumber }
}

/**
 * What a format does when a tracking code matches several Ship With Faire shipments of the invoicing carrier.
 */
internal enum class DtfInvoiceMultipleMatchPolicy {
    /** Several matches are ambiguous and the charge is not attributed. */
    REQUIRE_UNIQUE,

    /**
     * The most recently created match is taken. DHL gives every parcel of a multi-parcel shipment the same tracking
     * code, so several matches are expected and any of them leads to the same brand order.
     */
    MOST_RECENT,
}
