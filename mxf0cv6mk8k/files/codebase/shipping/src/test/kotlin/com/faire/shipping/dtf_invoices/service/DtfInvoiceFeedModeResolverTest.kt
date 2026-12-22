package com.faire.shipping.dtf_invoices.service

import com.faire.core.logging.LogLevel
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.DtfInvoiceFeedModeEnum.DtfInvoiceFeedMode
import com.faire.settings.FakeSettings
import com.faire.settings.StreamlinedDtfSetting
import com.faire.settings.StreamlinedDtfSetting.DTF_CARRIER_INVOICE_FEED_MODES
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.DHL_DUTY_INVOICES
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.DHL_SFTP
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.FEDEX_US_CA
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.UPS_EDI
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val MISSING_FEED_LOG = "DTF carrier invoice feed is missing from DTF_CARRIER_INVOICE_FEED_MODES, so it is skipped"
private const val UNRECOGNIZED_MODE_LOG =
    "DTF carrier invoice feed has an unrecognized mode in DTF_CARRIER_INVOICE_FEED_MODES, so it is skipped"
private const val UNRECOGNIZED_KEYS_LOG = "DTF_CARRIER_INVOICE_FEED_MODES has keys that name no DTF carrier invoice feed"
private const val SHARED_SOURCE_LOG =
    "DTF carrier invoice feed is ENABLED alongside another feed of its invoice format, so it is skipped"

@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceFeedModeResolverTest {
    private val settings = FakeSettings.create(definitions = setOf(StreamlinedDtfSetting))
    private val resolver = DtfInvoiceFeedModeResolver(settings)
    private lateinit var previousLogLevel: LogLevel

    @BeforeEach
    fun setUp() {
        previousLogLevel = Logger.filterLogLevel
        Logger.addExternalLoggerFactory(TestInfoAppender.getFactory(), TestWarningAppender.getFactory())
        Logger.filterLogLevel = LogLevel.INFO
        TestWarningAppender.reset()
    }

    @AfterEach
    fun tearDown() {
        Logger.filterLogLevel = previousLogLevel
    }

    @Test
    fun `every feed is enabled by default except DHL_SFTP, which is skipped without a warning`() {
        assertThat(DtfInvoiceFeed.entries.associateWith { resolver.modeOf(it) }).isEqualTo(
            mapOf(
                DHL_DUTY_INVOICES to DtfInvoiceFeedMode.ENABLED,
                DHL_SFTP to DtfInvoiceFeedMode.SKIPPED,
                FEDEX_US_CA to DtfInvoiceFeedMode.ENABLED,
                UPS_EDI to DtfInvoiceFeedMode.ENABLED,
            ),
        )
        assertThat(TestWarningAppender.takeMessages()).isEmpty()
    }

    @Test
    fun `each feed takes the mode configured for its name, and an explicit SKIPPED is not warned about`() {
        writeModes(
            DHL_DUTY_INVOICES.name to DtfInvoiceFeedMode.SKIPPED,
            FEDEX_US_CA.name to DtfInvoiceFeedMode.PARSE_ONLY,
            UPS_EDI.name to DtfInvoiceFeedMode.ENABLED,
        )

        assertThat(resolver.modeOf(DHL_DUTY_INVOICES)).isEqualTo(DtfInvoiceFeedMode.SKIPPED)
        assertThat(resolver.modeOf(FEDEX_US_CA)).isEqualTo(DtfInvoiceFeedMode.PARSE_ONLY)
        assertThat(resolver.modeOf(UPS_EDI)).isEqualTo(DtfInvoiceFeedMode.ENABLED)
        assertThat(TestWarningAppender.takeMessages()).isEmpty()
    }

    @Test
    fun `a feed missing from the setting resolves to the unknown mode with a warning naming it`() {
        writeModes(FEDEX_US_CA.name to DtfInvoiceFeedMode.ENABLED)

        assertThat(resolver.modeOf(UPS_EDI)).isEqualTo(DtfInvoiceFeedMode.DTF_INVOICE_FEED_MODE_UNKNOWN)
        assertThat(TestWarningAppender.takeLastEntryContaining { it.message == MISSING_FEED_LOG }!!.metadata)
            .containsAllEntriesOf(mapOf<String, Any>("feed" to UPS_EDI.name).withLogKeys())
    }

    @Test
    fun `a feed with an unrecognized mode resolves to the unknown mode with a warning naming it`() {
        writeModes(FEDEX_US_CA.name to DtfInvoiceFeedMode.DTF_INVOICE_FEED_MODE_UNKNOWN)

        assertThat(resolver.modeOf(FEDEX_US_CA)).isEqualTo(DtfInvoiceFeedMode.DTF_INVOICE_FEED_MODE_UNKNOWN)
        assertThat(TestWarningAppender.takeLastEntryContaining { it.message == UNRECOGNIZED_MODE_LOG }!!.metadata)
            .containsAllEntriesOf(mapOf<String, Any>("feed" to FEDEX_US_CA.name).withLogKeys())
    }

    @Test
    fun `keys that name no feed are warned about without changing the configured feeds`() {
        writeModes(
            DHL_DUTY_INVOICES.name to DtfInvoiceFeedMode.ENABLED,
            FEDEX_US_CA.name to DtfInvoiceFeedMode.ENABLED,
            UPS_EDI.name to DtfInvoiceFeedMode.ENABLED,
            "FEDEX_USCA" to DtfInvoiceFeedMode.PARSE_ONLY,
        )

        assertThat(resolver.modeOf(FEDEX_US_CA)).isEqualTo(DtfInvoiceFeedMode.ENABLED)
        assertThat(TestWarningAppender.takeLastEntryContaining { it.message == UNRECOGNIZED_KEYS_LOG }!!.metadata)
            .containsAllEntriesOf(mapOf<String, Any>("unrecognizedKeys" to "FEDEX_USCA").withLogKeys())
    }

    @Test
    fun `feeds of one invoice format that are both enabled each resolve to the unknown mode with a warning`() {
        writeModes(
            DHL_DUTY_INVOICES.name to DtfInvoiceFeedMode.ENABLED,
            DHL_SFTP.name to DtfInvoiceFeedMode.ENABLED,
            FEDEX_US_CA.name to DtfInvoiceFeedMode.ENABLED,
            UPS_EDI.name to DtfInvoiceFeedMode.ENABLED,
        )

        assertThat(DtfInvoiceFeed.entries.associateWith { resolver.modeOf(it) }).isEqualTo(
            mapOf(
                DHL_DUTY_INVOICES to DtfInvoiceFeedMode.DTF_INVOICE_FEED_MODE_UNKNOWN,
                DHL_SFTP to DtfInvoiceFeedMode.DTF_INVOICE_FEED_MODE_UNKNOWN,
                FEDEX_US_CA to DtfInvoiceFeedMode.ENABLED,
                UPS_EDI to DtfInvoiceFeedMode.ENABLED,
            ),
        )
        assertThat(TestWarningAppender.takeLastEntryContaining { it.message == SHARED_SOURCE_LOG }!!.metadata)
            .containsAllEntriesOf(
                mapOf<String, Any>(
                    "feed" to DHL_SFTP.name,
                    "invoiceFormat" to DtfInvoiceFormat.DHL.name,
                    "otherEnabledFeeds" to DHL_DUTY_INVOICES.name,
                ).withLogKeys(),
            )
    }

    @Test
    fun `a feed keeps its mode while no other feed of its invoice format is enabled`() {
        writeModes(
            DHL_DUTY_INVOICES.name to DtfInvoiceFeedMode.ENABLED,
            DHL_SFTP.name to DtfInvoiceFeedMode.PARSE_ONLY,
            FEDEX_US_CA.name to DtfInvoiceFeedMode.ENABLED,
            UPS_EDI.name to DtfInvoiceFeedMode.ENABLED,
        )

        assertThat(resolver.modeOf(DHL_DUTY_INVOICES)).isEqualTo(DtfInvoiceFeedMode.ENABLED)
        assertThat(resolver.modeOf(DHL_SFTP)).isEqualTo(DtfInvoiceFeedMode.PARSE_ONLY)
        assertThat(TestWarningAppender.takeMessages()).isEmpty()
    }

    @Test
    fun `an empty map leaves every feed with the unknown mode`() {
        writeModes()

        assertThat(DtfInvoiceFeed.entries.map { resolver.modeOf(it) })
            .containsOnly(DtfInvoiceFeedMode.DTF_INVOICE_FEED_MODE_UNKNOWN)
    }

    private fun writeModes(vararg modes: Pair<String, DtfInvoiceFeedMode>) {
        settings.writeSingleValue(DTF_CARRIER_INVOICE_FEED_MODES, mapOf(*modes))
    }
}
