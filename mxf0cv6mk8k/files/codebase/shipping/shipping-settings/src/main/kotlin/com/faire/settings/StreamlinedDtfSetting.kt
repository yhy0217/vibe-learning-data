package com.faire.settings

import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.DtfInvoiceFeedModeEnum.DtfInvoiceFeedMode
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.SettingIdentifierType.NoIdentifier
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object StreamlinedDtfSetting : ObjectSettingsCollectionDefinition(ProductArea.DUTIES) {
    val DTF_CARRIER_INVOICE_FEED_MODES: ConfigurationSetting<Map<String, DtfInvoiceFeedMode>, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
        How much of the Streamlined DTF carrier invoice ingestion job runs for each feed, keyed by
        DtfInvoiceFeed name and read once at the start of each feed run, so a change takes effect from each
        feed's next run and a run already in progress finishes in the mode it started with. A feed that is
        missing, or whose mode is not recognized, is skipped, logged as a warning and recorded under the
        DTF_INVOICE_FEED_MODE_UNKNOWN mode; set a feed to SKIPPED to skip it on purpose. Keys that name no
        DtfInvoiceFeed are logged as a warning too. Feeds that deliver the same invoices share an invoice format,
        and at most one feed per format may be ENABLED: when two are, both are skipped the same way.

        SKIPPED: the run reads nothing and records SKIPPED_DISABLED. Objects stay under the feed prefix and
        keep aging exactly as under PARSE_ONLY, including toward the bucket's 90-day retention.
        PARSE_ONLY: every unprocessed object is listed, fetched and parsed and its rows and charges reported,
        each charge broken down into duties, taxes and fees from the carrier's charge columns and the
        breakdown reported on faire.shipping.dtf_invoice_charge.breakdown, but no shipment is looked up, no
        cost is written and no object moves. Each parsed object is retained
        under its feed prefix whatever its age, as REJECTED_ROWS or DISCARDED_CHARGES when it has a parsing
        gap and as PERSISTENCE_DISABLED otherwise, and gets its first resolution pass on the first run after
        the feed is ENABLED, within the bucket's 90-day retention. An object already older than
        DTF_CARRIER_INVOICE_RETRY_WINDOW_HOURS by then moves to failed/ if that pass leaves charges
        unresolved; moving it back under the feed prefix retries it.
        ENABLED: costs are stored, each with its charge's duty, tax and fee totals and fee details when its
        breakdown is complete, and accounted-for objects move out of the feed prefix.

        Unless a feed is SKIPPED, its carrier's charge column headers are checked with the rest of the header,
        so a charge column header that does not match holds the file as an unrecognized layout.

        To stop storing costs everywhere while parsing and its alerts keep running, set every feed to
        PARSE_ONLY. Each feed stops storing costs from its next run; a run already in progress finishes as it
        started.
        """.trimIndent(),
        defaultValue = mapOf(
            "DHL_DUTY_INVOICES" to DtfInvoiceFeedMode.ENABLED,
            "DHL_SFTP" to DtfInvoiceFeedMode.SKIPPED,
            "FEDEX_US_CA" to DtfInvoiceFeedMode.ENABLED,
            "UPS_EDI" to DtfInvoiceFeedMode.ENABLED,
        ),
        productArea = ProductArea.DUTIES,
    )

    val DTF_FEDEX_BILLING_CURRENCIES: ConfigurationSetting<Map<String, String>, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
        The currency each FedEx DTF billing account is invoiced in, keyed by account number, as an ISO 4217 code.
        FedEx invoice files do not state the billing currency: their only currency columns describe the value
        of the goods. FedEx carrier invoice ingestion therefore reads every amount on a row in its account's
        currency from here. UPS and DHL invoice files state their billing currency, so this setting does not
        apply to them.

        There is no fallback currency. A FedEx row billed to an allowed account that has no currency here, or
        whose code is not a valid currency, fails its whole file as a parse failure. The file stays under the
        feed prefix and is retried on every run, so it is stored once the account's currency is added.
        """.trimIndent(),
        defaultValue = mapOf(),
        defaultTestValue = mapOf(DtfBillingAccount.FEDEX_US.accountNumber to "USD"),
        productArea = ProductArea.DUTIES,
    )

    val DTF_CARRIER_INVOICE_RETRY_WINDOW_HOURS: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = NoIdentifier,
        docs = """
        How long the Streamlined DTF carrier invoice ingestion job keeps retrying an invoice
        object whose charges did not all resolve to a shipment. Such an object stays in its
        feed prefix and is re-read every run until its lastModified is older than now minus this
        many hours; it is then moved to the feed's failed/ subfolder (not processed/) and its
        remaining unresolved charges are lost. Moving it back into the feed prefix retries it.
        """.trimIndent(),
        defaultValue = 24,
        defaultTestValue = 24,
        productArea = ProductArea.DUTIES,
    )
}
