package com.faire.shipping.dtf_invoices.service

import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.DtfInvoiceChargeBreakdownModeEnum.DtfInvoiceChargeBreakdownMode
import com.faire.proto.shipping.DtfInvoiceFeedModeEnum.DtfInvoiceFeedMode
import com.faire.settings.Settings
import com.faire.settings.StreamlinedDtfSetting.DTF_CARRIER_INVOICE_FEED_MODES
import com.faire.settings.definitions.ConfigurationSetting
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.DUTIES)

@Singleton
@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceFeedModeResolver @Inject constructor(
    private val settings: Settings,
) {
    fun modeOf(feed: DtfInvoiceFeed): DtfInvoiceFeedMode {
        val modes = perFeedValues(feed, DTF_CARRIER_INVOICE_FEED_MODES)
        if (feed.name !in modes) {
            warn(feed, "DTF carrier invoice feed is missing from DTF_CARRIER_INVOICE_FEED_MODES, so it is skipped")
            return DtfInvoiceFeedMode.DTF_INVOICE_FEED_MODE_UNKNOWN
        }
        val mode = modes[feed.name]
        if (mode == null || mode == DtfInvoiceFeedMode.DTF_INVOICE_FEED_MODE_UNKNOWN) {
            warn(feed, "DTF carrier invoice feed has an unrecognized mode in DTF_CARRIER_INVOICE_FEED_MODES, so it is skipped")
            return DtfInvoiceFeedMode.DTF_INVOICE_FEED_MODE_UNKNOWN
        }
        val otherEnabledFeeds = otherEnabledFeedsOfFormat(feed, modes)
        if (mode == DtfInvoiceFeedMode.ENABLED && otherEnabledFeeds.isNotEmpty()) {
            warn(
                feed = feed,
                message = "DTF carrier invoice feed is ENABLED alongside another feed of its invoice format, so it is skipped",
                extraMetadata = mapOf(
                    "invoiceFormat" to feed.invoiceFormat.name,
                    "otherEnabledFeeds" to otherEnabledFeeds.joinToString { it.name },
                ),
            )
            return DtfInvoiceFeedMode.DTF_INVOICE_FEED_MODE_UNKNOWN
        }
        return mode
    }

    private fun otherEnabledFeedsOfFormat(
        feed: DtfInvoiceFeed,
        modes: Map<String, DtfInvoiceFeedMode>,
    ): List<DtfInvoiceFeed> = DtfInvoiceFeed.entries.filter {
        it != feed && it.invoiceFormat == feed.invoiceFormat && modes[it.name] == DtfInvoiceFeedMode.ENABLED
    }

    private fun <V> perFeedValues(feed: DtfInvoiceFeed, setting: ConfigurationSetting<Map<String, V>, Unit>): Map<String, V> {
        val values = settings.get(setting)
        val feedNames = DtfInvoiceFeed.entries.mapTo(mutableSetOf()) { it.name }
        val unrecognizedKeys = values.keys.filterNot { it in feedNames }.sorted()
        if (unrecognizedKeys.isNotEmpty()) {
            warn(
                feed = feed,
                message = "${setting.metadata.name} has keys that name no DTF carrier invoice feed",
                extraMetadata = mapOf("unrecognizedKeys" to unrecognizedKeys.joinToString()),
            )
        }
        return values
    }

    private fun warn(feed: DtfInvoiceFeed, message: String, extraMetadata: Map<String, Any> = mapOf()) {
        logger.warn(
            message = message,
            metadata = CustomLogDetails.metadata(
                mapOf("feed" to feed.name, "carrier" to feed.invoiceFormat.shipmentCarrier.name) + extraMetadata,
            ),
        )
    }
}

internal val DtfInvoiceChargeBreakdownMode.storesChargeBreakdowns: Boolean
    get() = this == DtfInvoiceChargeBreakdownMode.STORE

internal val DtfInvoiceChargeBreakdownMode.readsChargeComponents: Boolean
    get() = when (this) {
        DtfInvoiceChargeBreakdownMode.PARSE, DtfInvoiceChargeBreakdownMode.STORE -> true
        DtfInvoiceChargeBreakdownMode.OFF, DtfInvoiceChargeBreakdownMode.DTF_INVOICE_CHARGE_BREAKDOWN_MODE_UNKNOWN -> false
    }
