package com.faire.shipping.dtf_invoices.service

import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogLevel
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.MetricAssert.CounterAssert
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.proto.shipping.DtfInvoiceFeedModeEnum.DtfInvoiceFeedMode
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeBreakdown.Complete
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeBreakdown.Incomplete
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Duty
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory.Unknown
import com.faire.shipping.dtf_invoices.service.DtfInvoiceDiscardReason.AmountOverflow
import com.faire.shipping.dtf_invoices.service.DtfInvoiceDiscardReason.MixedAccountNumber
import com.faire.shipping.dtf_invoices.service.DtfInvoiceDiscardReason.MixedCurrency
import com.faire.shipping.dtf_invoices.service.DtfInvoiceDiscardReason.MixedInvoiceDate
import com.faire.shipping.dtf_invoices.service.DtfInvoiceDiscardReason.RowRejected
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.DHL_DUTY_INVOICES
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.FEDEX_US_CA
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.UPS_EDI
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRetainedReason.PERSISTENCE_DISABLED
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowIssue.Rejected
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowIssue.Skipped
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.ACCOUNT_MISSING
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.ACCOUNT_NOT_ALLOWED
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.NON_SHIPMENT_LINE_TYPE
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRowSkipReason.NO_AMOUNT_DUE
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceChargeAmountMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceChargeBreakdownMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceChargeDiscardReasonMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceChargeProcessedMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceChargeUnresolvedShipmentMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceCostWrittenMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceFeedLabelScope
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceFeedRunMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceObjectListedMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceObjectProcessedMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceRowProcessedMetric
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceRowRejectionReasonMetric
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.tuple
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.joda.time.LocalDate
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceChargeBreakdownMetric.Outcome as ChargeBreakdownOutcome
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceChargeDiscardReasonMetric.Reason as MetricDiscardReason
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceChargeProcessedMetric.Outcome as ChargeOutcome
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceChargeUnresolvedShipmentMetric.Reason as UnresolvedShipmentReason
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceCostWrittenMetric.Outcome as CostOutcome
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceFeedRunMetric.Outcome as FeedRunOutcome
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceObjectListedMetric.Outcome as ListedOutcome
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceObjectProcessedMetric.Outcome as ObjectOutcome
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceRowProcessedMetric.Outcome as RowOutcome
import com.faire.shipping.dtf_invoices.service.metrics.DtfInvoiceRowRejectionReasonMetric.Reason as MetricRejectionReason

private const val OBJECT_KEY = "files/invoices/csvs/fedex/us_cad/fedex.csv"
private const val FEED_SUMMARY_LOG = "DTF carrier invoice ingestion feed summary"
private const val DISCARDED_CHARGE_LOG = "Discarded DTF carrier invoice charge"
private const val INCOMPLETE_CHARGE_BREAKDOWN_LOG = "DTF carrier invoice charge breakdown is incomplete"
private const val UNMAPPED_CHARGE_CODE_LOG = "DTF carrier invoice charge code is unmapped"
private const val PARSED_FILE_LOG = "Parsed DTF carrier invoice file"
private const val MOVED_TO_FAILED_LOG = "Moved DTF carrier invoice to failed/ with unresolved charges"
private const val UNRECOGNIZED_ACCOUNT_LOG =
    "DTF carrier invoice rows were skipped for an unrecognized billing account"
private val CHARGE_KEY = DtfInvoiceChargeKey(carrierInvoiceId = "260400001", trackingCode = "875384370001")
private val MIXED_CURRENCIES = MixedCurrency(setOf(CurrencyUnit.USD, CurrencyUnit.CAD))
private val FEED = DtfInvoiceFeedLabelScope.Labels.FEED
private val FEED_RUN_OUTCOME = DtfInvoiceFeedRunMetric.Labels.OUTCOME
private val FEED_RUN_MODE = DtfInvoiceFeedRunMetric.Labels.MODE
private val LISTED_OUTCOME = DtfInvoiceObjectListedMetric.Labels.OUTCOME
private val RETAINED_REASON = DtfInvoiceObjectListedMetric.Labels.REASON
private val OBJECT_OUTCOME = DtfInvoiceObjectProcessedMetric.Labels.OUTCOME
private val ROW_OUTCOME = DtfInvoiceRowProcessedMetric.Labels.OUTCOME
private val REJECTION_REASON = DtfInvoiceRowRejectionReasonMetric.Labels.REASON
private val CHARGE_OUTCOME = DtfInvoiceChargeProcessedMetric.Labels.OUTCOME
private val CHARGE_CURRENCY = DtfInvoiceChargeAmountMetric.Labels.CURRENCY
private val DISCARD_REASON = DtfInvoiceChargeDiscardReasonMetric.Labels.REASON
private val CHARGE_BREAKDOWN_OUTCOME = DtfInvoiceChargeBreakdownMetric.Labels.OUTCOME
private val COMPLETE_CHARGE_BREAKDOWN = Complete(
    duties = listOf(chargeDuty("Customs Duty", amountMinor = 1250L)),
    taxes = listOf(chargeTax("Original VAT", amountMinor = 550L)),
    fees = listOf(chargeFee("Storage Fee", amountMinor = 200L)),
)
private val UNRESOLVED_REASON = DtfInvoiceChargeUnresolvedShipmentMetric.Labels.REASON
private val COST_OUTCOME = DtfInvoiceCostWrittenMetric.Labels.OUTCOME
private val MOVED_TO_PROCESSED = DtfInvoiceMoveOutcome.Moved(DtfInvoiceMoveDestination.PROCESSED)

@TagProductArea(ProductArea.DUTIES)
@ExtendWith(TestMetricsExtension::class)
internal class DtfInvoiceFeedReporterTest {
    private lateinit var previousLogLevel: LogLevel

    @BeforeEach
    fun setUp() {
        previousLogLevel = Logger.filterLogLevel
        Logger.addExternalLoggerFactory(TestInfoAppender.getFactory(), TestWarningAppender.getFactory())
        Logger.filterLogLevel = LogLevel.INFO
        TestInfoAppender.reset()
        TestWarningAppender.reset()
    }

    @AfterEach
    fun tearDown() {
        Logger.filterLogLevel = previousLogLevel
    }

    @Test
    fun `the feed summary counts every object outcome, row and charge reported before finish`() {
        val reporter = reporter()
        reporter.report(
            parsed(
                moveOutcome = DtfInvoiceMoveOutcome.Moved(DtfInvoiceMoveDestination.PROCESSED),
                charges = listOf(charge("875384370001"), charge("875384370002")),
                rowsParsed = 3,
                skipped = listOf(Skipped(rowNumber = 5, reason = ACCOUNT_NOT_ALLOWED)),
            ),
        )
        reporter.report(parsed(moveOutcome = DtfInvoiceMoveOutcome.Moved(DtfInvoiceMoveDestination.FAILED)))
        reporter.report(parsed(moveOutcome = DtfInvoiceMoveOutcome.MoveFailed(IllegalStateException("denied"))))
        reporter.report(
            parsed(
                moveOutcome = DtfInvoiceMoveOutcome.Retained(DtfInvoiceRetainedReason.REJECTED_ROWS),
                rejected = listOf(rejected(3, setOf(DtfInvoiceRowRejectionReason.BLANK))),
                discardedGroups = listOf(
                    discarded(RowRejected(listOf(3))),
                ),
            ),
        )
        reporter.report(unrecognizedLayout())
        reporter.report(failed())

        reporter.finish(listFailure = null)

        assertThat(summaryLog()).containsAllEntriesOf(
            mapOf<String, Any>(
                "prefixEmpty" to false,
                "listFailed" to false,
                "objectsListed" to 6,
                "objectsFetched" to 4,
                "objectsFailed" to 1,
                "objectsWithUnrecognizedLayout" to 1,
                "objectsMovedToProcessed" to 1,
                "objectsMovedToFailed" to 1,
                "objectsMoveFailed" to 1,
                "rowsParsed" to 3,
                "rowsSkipped" to 1,
                "rowsRejected" to 1,
                "chargesParsed" to 2,
                "chargesDiscarded" to 1,
            ).withLogKeys(),
        )
    }

    @Test
    fun `a feed with nothing to ingest reports an empty prefix`() {
        reporter().finish(listFailure = null)

        assertThat(summaryLog()).containsAllEntriesOf(
            mapOf<String, Any>("prefixEmpty" to true, "listFailed" to false, "objectsListed" to 0).withLogKeys(),
        )
    }

    @Test
    fun `a failed listing is warned about and is not reported as an empty prefix`() {
        reporter().finish(listFailure = IllegalStateException("s3 is down"))

        val warning = TestWarningAppender.takeLastEntryContaining {
            it.message == "Failed to list DTF carrier invoice prefix"
        }!!
        assertThat(warning.metadata).containsAllEntriesOf(
            mapOf<String, Any>("feed" to FEDEX_US_CA.name, "s3Prefix" to FEDEX_US_CA.s3Prefix).withLogKeys(),
        )
        assertThat(summaryLog()).containsAllEntriesOf(
            mapOf<String, Any>("prefixEmpty" to false, "listFailed" to true, "objectsListed" to 0).withLogKeys(),
        )
    }

    @Test
    fun `a run that failed partway is warned about and summarizes what it reported`() {
        val reporter = reporter()
        reporter.report(unrecognizedLayout())

        reporter.fail(IllegalStateException("settings read failed"))

        assertFeedRun(FEDEX_US_CA, FeedRunOutcome.FAILED)
        val warning = TestWarningAppender.takeLastEntryContaining {
            it.message == "DTF carrier invoice ingestion feed run failed"
        }!!
        assertThat(warning.metadata).containsAllEntriesOf(mapOf<String, Any>("feed" to FEDEX_US_CA.name).withLogKeys())
        assertThat(summaryLog()).containsAllEntriesOf(
            mapOf<String, Any>(
                "prefixEmpty" to false,
                "listFailed" to false,
                "runFailed" to true,
                "objectsListed" to 1,
            ).withLogKeys(),
        )
    }

    @Test
    fun `a run skipped because the feed is locked is counted and warned about`() {
        reporter().skipLocked(reason = "lock held")

        assertFeedRun(FEDEX_US_CA, FeedRunOutcome.SKIPPED_LOCKED)
        val warning = TestWarningAppender.takeLastEntryContaining {
            it.message == "Skipped DTF carrier invoice ingestion feed run because another run holds its lock"
        }!!
        assertThat(warning.metadata).containsAllEntriesOf(
            mapOf<String, Any>("feed" to FEDEX_US_CA.name, "reason" to "lock held").withLogKeys(),
        )
    }

    @Test
    fun `a run skipped because the feed is SKIPPED is counted under its mode`() {
        reporter(DtfInvoiceFeedMode.SKIPPED).skipDisabled()

        assertFeedRun(FEDEX_US_CA, FeedRunOutcome.SKIPPED_DISABLED, DtfInvoiceFeedMode.SKIPPED)
        val info = TestInfoAppender.takeLastEntryContaining {
            it.message == "Skipped DTF carrier invoice ingestion feed run because the feed is SKIPPED or has no recognized mode"
        }!!
        assertThat(info.metadata).containsAllEntriesOf(
            mapOf<String, Any>("feed" to FEDEX_US_CA.name, "mode" to "SKIPPED").withLogKeys(),
        )
        assertThat(TestWarningAppender.takeMessages()).isEmpty()
    }

    @Test
    fun `each object problem is warned about as it is reported`() {
        val reporter = reporter()

        reporter.report(unrecognizedLayout())
        reporter.report(failed())
        reporter.report(parsed(write = DtfInvoiceCostWrite.Failed(IllegalStateException("crdb is down"))))
        reporter.report(parsed(moveOutcome = DtfInvoiceMoveOutcome.MoveFailed(IllegalStateException("denied"))))
        reporter.report(
            parsed(
                rejected = listOf(rejected(3, setOf(DtfInvoiceRowRejectionReason.BLANK))),
                discardedGroups = listOf(
                    discarded(MIXED_CURRENCIES),
                ),
            ),
        )

        assertThat(TestWarningAppender.takeMessages()).containsExactly(
            "DTF carrier invoice has an unrecognized CSV layout",
            "Failed to ingest DTF carrier invoice",
            "Failed to persist DTF carrier invoice charges",
            "Failed to move DTF carrier invoice out of its feed prefix",
            "Rejected DTF carrier invoice row",
            DISCARDED_CHARGE_LOG,
        )
    }

    @Test
    fun `a feed that listed and read everything in its window records a healthy run`() {
        report(objects = parsedObjects(3, MOVED_TO_PROCESSED))

        assertFeedRun(FEDEX_US_CA, FeedRunOutcome.OK).recordedNoOtherMetrics()
        assertListed(ListedOutcome.PROCESSED, 3).recordedNoOtherMetrics()
        assertObjectProcessed(ObjectOutcome.SUCCESS, 3)
    }

    @Test
    fun `a fetch failure and a parse failure are told apart`() {
        report(
            objects = listOf(
                failed(DtfInvoiceObjectFailureStage.FETCH),
                failed(DtfInvoiceObjectFailureStage.PARSE),
            ),
        )

        assertObjectProcessed(ObjectOutcome.FETCH_FAILED, 1)
        assertObjectProcessed(ObjectOutcome.PARSE_FAILED, 1)
    }

    @Test
    fun `an unrecognized layout is counted apart from a parse failure`() {
        report(objects = listOf(unrecognizedLayout()))

        assertObjectProcessed(ObjectOutcome.UNRECOGNIZED_LAYOUT, 1)
        assertThatMetric(DtfInvoiceObjectProcessedMetric)
            .withLabels(FEED withValue FEDEX_US_CA, OBJECT_OUTCOME withValue ObjectOutcome.PARSE_FAILED)
            .recordedNoMetrics()
    }

    @Test
    fun `an object that parsed but failed to persist is not counted as a success`() {
        report(
            objects = listOf(parsed(write = DtfInvoiceCostWrite.Failed(IllegalStateException("crdb is down")))),
        )

        assertObjectProcessed(ObjectOutcome.PERSIST_FAILED, 1)
        assertThatMetric(DtfInvoiceObjectProcessedMetric)
            .withLabels(FEED withValue FEDEX_US_CA, OBJECT_OUTCOME withValue ObjectOutcome.SUCCESS)
            .recordedNoMetrics()
    }

    @Test
    fun `an object parsed while the feed is PARSE_ONLY is still counted as a success`() {
        report(mode = DtfInvoiceFeedMode.PARSE_ONLY, objects = listOf(parsedWhileParseOnly()))

        assertObjectProcessed(ObjectOutcome.SUCCESS, 1)
        assertRetained(PERSISTENCE_DISABLED, 1)
        assertFeedRun(FEDEX_US_CA, FeedRunOutcome.OK, DtfInvoiceFeedMode.PARSE_ONLY)
        assertThat(summaryLog()).containsAllEntriesOf(mapOf<String, Any>("mode" to "PARSE_ONLY").withLogKeys())
    }

    @Test
    fun `every row outcome is counted under its own label`() {
        report(
            objects = listOf(
                parsed(
                    rowsParsed = 7,
                    skipped = listOf(
                        Skipped(rowNumber = 1, reason = NON_SHIPMENT_LINE_TYPE),
                        Skipped(rowNumber = 2, reason = NON_SHIPMENT_LINE_TYPE),
                        Skipped(rowNumber = 3, reason = NO_AMOUNT_DUE),
                        Skipped(rowNumber = 4, reason = ACCOUNT_MISSING),
                        Skipped(rowNumber = 5, reason = ACCOUNT_NOT_ALLOWED, observedAccountNumber = "999888777"),
                    ),
                    rejected = listOf(
                        rejected(6, setOf(DtfInvoiceRowRejectionReason.BLANK)),
                        rejected(7, setOf(DtfInvoiceRowRejectionReason.BLANK), chargeKey = null),
                    ),
                ),
            ),
        )

        assertRowProcessed(RowOutcome.PARSED, 7)
        assertRowProcessed(RowOutcome.REJECTED, 1)
        assertRowProcessed(RowOutcome.UNATTRIBUTABLE, 1)
        assertRowProcessed(RowOutcome.SKIPPED_NON_SHIPMENT, 2)
        assertRowProcessed(RowOutcome.SKIPPED_NO_AMOUNT_DUE, 1)
        assertRowProcessed(RowOutcome.SKIPPED_ACCOUNT_MISSING, 1)
        assertRowProcessed(RowOutcome.SKIPPED_ACCOUNT_NOT_ALLOWED, 1)
    }

    @Test
    fun `row counts are summed across the objects of a feed`() {
        report(objects = listOf(parsed(rowsParsed = 2), parsed(rowsParsed = 3)))

        assertRowProcessed(RowOutcome.PARSED, 5)
    }

    @Test
    fun `an object with no rows records no row counts`() {
        report(objects = listOf(parsed()))

        assertThatMetric(DtfInvoiceRowProcessedMetric).withAnyLabels().recordedNoMetrics()
        assertThatMetric(DtfInvoiceRowRejectionReasonMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `a row failing several columns counts each of its distinct reasons once`() {
        report(
            objects = listOf(
                parsed(
                    rejected = listOf(
                        rejected(1, setOf(DtfInvoiceRowRejectionReason.BLANK)),
                        rejected(
                            2,
                            setOf(DtfInvoiceRowRejectionReason.BLANK, DtfInvoiceRowRejectionReason.INVALID_DATE),
                        ),
                        rejected(3, setOf(DtfInvoiceRowRejectionReason.INVALID_AMOUNT)),
                    ),
                ),
            ),
        )

        assertRowProcessed(RowOutcome.REJECTED, 3)
        assertRejectionReason(MetricRejectionReason.BLANK, 2)
        assertRejectionReason(MetricRejectionReason.INVALID_DATE, 1)
        assertRejectionReason(MetricRejectionReason.INVALID_AMOUNT, 1)
    }

    @Test
    fun `only rejected rows with no readable charge key count as unattributable`() {
        report(
            objects = listOf(
                parsed(
                    rejected = listOf(
                        rejected(1, setOf(DtfInvoiceRowRejectionReason.BLANK), chargeKey = null),
                        rejected(2, setOf(DtfInvoiceRowRejectionReason.BLANK)),
                    ),
                ),
            ),
        )

        assertRowProcessed(RowOutcome.UNATTRIBUTABLE, 1)
        assertRowProcessed(RowOutcome.REJECTED, 1)
    }

    @Test
    fun `an unattributable rejected row logs a blank charge key`() {
        report(
            objects = listOf(
                parsed(rejected = listOf(rejected(4, setOf(DtfInvoiceRowRejectionReason.BLANK), chargeKey = null))),
            ),
        )

        val warning = TestWarningAppender.takeLastEntryContaining {
            it.message == "Rejected DTF carrier invoice row"
        }!!
        assertThat(warning.metadata).containsAllEntriesOf(
            mapOf<String, Any>("rowNumber" to 4, "carrierInvoiceId" to "", "trackingCode" to "").withLogKeys(),
        )
    }

    @Test
    fun `an object whose rows were all billed to an unrecognized account names it once`() {
        report(
            objects = listOf(
                parsed(
                    skipped = listOf(
                        Skipped(rowNumber = 1, reason = ACCOUNT_NOT_ALLOWED, observedAccountNumber = "999888777"),
                        Skipped(rowNumber = 2, reason = ACCOUNT_NOT_ALLOWED, observedAccountNumber = "999888777"),
                        Skipped(rowNumber = 3, reason = ACCOUNT_NOT_ALLOWED, observedAccountNumber = "111222333"),
                    ),
                ),
            ),
        )

        val entries = TestInfoAppender.takeLastEntriesContaining { it.message == UNRECOGNIZED_ACCOUNT_LOG }
        assertThat(entries).hasSize(1)
        assertThat(entries.single().metadata).containsAllEntriesOf(
            mapOf<String, Any>(
                "feed" to FEDEX_US_CA.name,
                "key" to OBJECT_KEY,
                "observedAccountNumbers" to "111222333, 999888777",
                "rowCountsByAccountNumber" to "111222333=1, 999888777=2",
            ).withLogKeys(),
        )
    }

    @Test
    fun `a missing account cell is not reported as an unrecognized account`() {
        report(objects = listOf(parsed(skipped = listOf(Skipped(rowNumber = 1, reason = ACCOUNT_MISSING)))))

        assertThat(TestInfoAppender.takeMessages()).doesNotContain(UNRECOGNIZED_ACCOUNT_LOG)
        assertRowProcessed(RowOutcome.SKIPPED_ACCOUNT_MISSING, 1)
    }

    @Test
    fun `every charge outcome is counted under its own label`() {
        report(
            objects = listOf(
                parsed(
                    charges = listOf(charge("875384370001"), charge("875384370002")),
                    discardedGroups = listOf(discarded(MIXED_CURRENCIES)),
                ),
            ),
        )

        assertChargeProcessed(ChargeOutcome.ACCEPTED, 2)
        assertChargeProcessed(ChargeOutcome.DISCARDED, 1)
    }

    @Test
    fun `each accepted charge records its amount under its currency`() {
        report(
            objects = listOf(
                parsed(
                    charges = listOf(
                        charge("875384370001", netChargeAmountMinor = 2000L),
                        charge("875384370002", netChargeAmountMinor = 125_000L),
                        charge("875384370003", netChargeAmountMinor = 350L, invoiceCurrency = CurrencyUnit.CAD),
                    ),
                ),
            ),
        )

        assertThatMetric(DtfInvoiceChargeAmountMetric)
            .withLabels(FEED withValue FEDEX_US_CA, CHARGE_CURRENCY withValue "USD")
            .hasMinValueOf(2000L)
            .hasMaxValueOf(125_000L)
        assertThatMetric(DtfInvoiceChargeAmountMetric)
            .withLabels(FEED withValue FEDEX_US_CA, CHARGE_CURRENCY withValue "CAD")
            .hasMinValueOf(350L)
            .hasMaxValueOf(350L)
    }

    @Test
    fun `each charge breakdown outcome is counted under its own label`() {
        report(
            objects = listOf(
                parsed(
                    charges = listOf(
                        charge("875384370001", breakdown = COMPLETE_CHARGE_BREAKDOWN),
                        charge("875384370002", breakdown = incompleteChargeBreakdown(Incomplete.Outcome.UNCLASSIFIED)),
                        charge("875384370003", breakdown = incompleteChargeBreakdown(Incomplete.Outcome.LINE_ITEMS_MISMATCH)),
                        charge("875384370004", breakdown = incompleteChargeBreakdown(Incomplete.Outcome.LINE_ITEMS_MISMATCH)),
                        charge("875384370005", breakdown = incompleteChargeBreakdown(Incomplete.Outcome.MALFORMED_COMPONENT)),
                        charge("875384370006"),
                    ),
                ),
            ),
        )

        assertChargeBreakdownOutcome(ChargeBreakdownOutcome.COMPLETE, 1)
        assertChargeBreakdownOutcome(ChargeBreakdownOutcome.UNCLASSIFIED, 1)
        assertChargeBreakdownOutcome(ChargeBreakdownOutcome.LINE_ITEMS_MISMATCH, 2)
        assertChargeBreakdownOutcome(ChargeBreakdownOutcome.MALFORMED_COMPONENT, 1)
    }

    @Test
    fun `charges that were not broken down record no breakdown counts or warnings`() {
        report(objects = listOf(parsed(charges = listOf(charge("875384370001"), charge("875384370002")))))

        assertThatMetric(DtfInvoiceChargeBreakdownMetric).withAnyLabels().recordedNoMetrics()
        assertThat(TestWarningAppender.takeLastEntriesContaining { it.message == INCOMPLETE_CHARGE_BREAKDOWN_LOG }).isEmpty()
    }

    @Test
    fun `a complete breakdown is not warned about`() {
        report(objects = listOf(parsed(charges = listOf(charge("875384370001", breakdown = COMPLETE_CHARGE_BREAKDOWN)))))

        assertThat(TestWarningAppender.takeLastEntriesContaining { it.message == INCOMPLETE_CHARGE_BREAKDOWN_LOG }).isEmpty()
    }

    @Test
    fun `an incomplete breakdown warns naming the charge, its gap and the charge components on each of its rows`() {
        val incompleteBreakdown = Incomplete(
            outcome = Incomplete.Outcome.UNCLASSIFIED,
            rows = listOf(
                DtfInvoiceRowChargeComponents(
                    rowNumber = 2,
                    components = listOf(
                        chargeComponent("Customs Duty", amountMinor = 1250L, category = Duty),
                        chargeComponent("Unlisted", code = "BRK 999", amountMinor = 750L, category = Unknown),
                    ),
                ),
                DtfInvoiceRowChargeComponents(rowNumber = 3, components = listOf()),
            ),
            gapMinor = 750L,
        )

        report(objects = listOf(parsed(charges = listOf(charge("875384370001", breakdown = incompleteBreakdown)))))

        val warning = TestWarningAppender.takeLastEntriesContaining { it.message == INCOMPLETE_CHARGE_BREAKDOWN_LOG }.single()
        assertThat(warning.metadata).containsAllEntriesOf(
            mapOf<String, Any>(
                "key" to OBJECT_KEY,
                "carrierInvoiceId" to "260400001",
                "trackingCode" to "875384370001",
                "outcome" to "UNCLASSIFIED",
                "netChargeAmount" to "20.00",
                "gapAmount" to "7.50",
                "invoiceCurrency" to "USD",
                "rowNumbers" to "2, 3",
                "chargeComponents" to "row 2: Customs Duty = 12.50 DUTY, BRK 999 Unlisted = 7.50 UNKNOWN; row 3: no charge components",
            ).withLogKeys(),
        )
    }

    @Test
    fun `a malformed breakdown warns naming each malformed charge component with its row`() {
        val incompleteBreakdown = Incomplete(
            outcome = Incomplete.Outcome.MALFORMED_COMPONENT,
            rows = listOf(
                DtfInvoiceRowChargeComponents(
                    rowNumber = 2,
                    components = listOf(chargeComponent("Customs Duty", amountMinor = 1250L, category = Duty)),
                    malformedComponents = listOf("Tracking ID Charge Amount_2 is not a valid amount: 'abc'"),
                ),
                DtfInvoiceRowChargeComponents(
                    rowNumber = 3,
                    components = listOf(),
                    malformedComponents = listOf("Tracking ID Charge Amount is blank"),
                ),
            ),
            gapMinor = null,
        )

        report(objects = listOf(parsed(charges = listOf(charge("875384370001", breakdown = incompleteBreakdown)))))

        val warning = TestWarningAppender.takeLastEntriesContaining { it.message == INCOMPLETE_CHARGE_BREAKDOWN_LOG }.single()
        assertThat(warning.metadata).containsAllEntriesOf(
            mapOf<String, Any>(
                "outcome" to "MALFORMED_COMPONENT",
                "gapAmount" to "",
                "chargeComponents" to "row 2: Customs Duty = 12.50 DUTY; row 3: no charge components",
                "malformedChargeComponents" to
                    "row 2: Tracking ID Charge Amount_2 is not a valid amount: 'abc'; row 3: Tracking ID Charge Amount is blank",
            ).withLogKeys(),
        )
    }

    @Test
    fun `a breakdown gap that could not be computed is logged blank`() {
        val incompleteBreakdown = incompleteChargeBreakdown(Incomplete.Outcome.LINE_ITEMS_MISMATCH, gapMinor = null)

        report(objects = listOf(parsed(charges = listOf(charge("875384370001", breakdown = incompleteBreakdown)))))

        val warning = TestWarningAppender.takeLastEntriesContaining { it.message == INCOMPLETE_CHARGE_BREAKDOWN_LOG }.single()
        assertThat(warning.metadata).containsAllEntriesOf(
            mapOf<String, Any>("outcome" to "LINE_ITEMS_MISMATCH", "gapAmount" to "").withLogKeys(),
        )
    }

    @Test
    fun `each unmapped charge code in an object is warned about once, with its charges and their total`() {
        val brokerFee = chargeComponent("Broker Fee", code = "BRK 999", amountMinor = 750L, category = Unknown)
        report(
            feed = UPS_EDI,
            objects = listOf(
                parsed(
                    charges = listOf(
                        charge(
                            "875384370001",
                            breakdown = unclassifiedBreakdown(
                                chargeComponent("Duty Amount", code = "GOV 201", amountMinor = 1250L, category = Duty),
                                brokerFee,
                            ),
                        ),
                        charge("875384370002", breakdown = unclassifiedBreakdown(brokerFee.copy(amountMinor = 250L))),
                        charge(
                            "875384370003",
                            breakdown = unclassifiedBreakdown(
                                chargeComponent("Excise", code = "GOV 299", amountMinor = 100L, category = Unknown),
                            ),
                        ),
                    ),
                ),
            ),
        )

        val warnings = TestWarningAppender.takeLastEntriesContaining { it.message == UNMAPPED_CHARGE_CODE_LOG }
        assertThat(warnings.map { it.metadata }).satisfiesExactlyInAnyOrder(
            { metadata ->
                assertThat(metadata).containsAllEntriesOf(
                    mapOf<String, Any>(
                        "feed" to "UPS_EDI",
                        "key" to OBJECT_KEY,
                        "chargeCodeKey" to "ups-brk-999",
                        "chargeCode" to "BRK 999",
                        "chargeName" to "Broker Fee",
                        "chargeCount" to 2,
                        "amounts" to "10.00 USD",
                        "sampleCarrierInvoiceId" to "260400001",
                        "sampleTrackingCode" to "875384370001",
                    ).withLogKeys(),
                )
            },
            { metadata ->
                assertThat(metadata).containsAllEntriesOf(
                    mapOf<String, Any>("chargeCodeKey" to "ups-gov-299", "chargeCount" to 1, "amounts" to "1.00 USD")
                        .withLogKeys(),
                )
            },
        )
    }

    @Test
    fun `the charge code key is the invoice format and the key the carrier's mapping looked up`() {
        val unionHandlingFee = chargeComponent(
            "Union Handling Fee",
            mappingKey = "UNION HANDLING FEE",
            amountMinor = 750L,
            category = Unknown,
        )

        report(objects = listOf(parsed(charges = listOf(charge("875384370001", breakdown = unclassifiedBreakdown(unionHandlingFee))))))

        val warning = TestWarningAppender.takeLastEntriesContaining { it.message == UNMAPPED_CHARGE_CODE_LOG }.single()
        assertThat(warning.metadata).containsAllEntriesOf(
            mapOf<String, Any>(
                "chargeCodeKey" to "fedex-union-handling-fee",
                "chargeCode" to "",
                "chargeName" to "Union Handling Fee",
            ).withLogKeys(),
        )
    }

    @Test
    fun `mapping keys that differ only by a blank code or punctuation share a charge code key`() {
        report(
            feed = UPS_EDI,
            objects = listOf(
                parsed(
                    charges = listOf("BRK ", " BRK", "DUTY/TAX", "DUTY TAX").mapIndexed { index, mappingKey ->
                        charge(
                            "87538437000$index",
                            breakdown = unclassifiedBreakdown(
                                chargeComponent("Charge", mappingKey = mappingKey, amountMinor = 100L, category = Unknown),
                            ),
                        )
                    },
                ),
            ),
        )

        val warnings = TestWarningAppender.takeLastEntriesContaining { it.message == UNMAPPED_CHARGE_CODE_LOG }
        assertThat(
            warnings.map { it.metadata[CustomLogDetails.key("chargeCodeKey")] to it.metadata[CustomLogDetails.key("chargeCount")] },
        ).containsExactlyInAnyOrder("ups-brk" to 2, "ups-duty-tax" to 2)
    }

    @Test
    fun `an unmapped charge code billed in several currencies totals each currency separately`() {
        val component = chargeComponent("Regulatory Charges", code = "XK", amountMinor = 750L, category = Unknown)

        report(
            feed = DHL_DUTY_INVOICES,
            objects = listOf(
                parsed(
                    charges = listOf(
                        charge("875384370001", breakdown = unclassifiedBreakdown(component)),
                        charge(
                            "875384370002",
                            invoiceCurrency = CurrencyUnit.CAD,
                            breakdown = unclassifiedBreakdown(component.copy(amountMinor = 300L)),
                        ),
                    ),
                ),
            ),
        )

        val warning = TestWarningAppender.takeLastEntriesContaining { it.message == UNMAPPED_CHARGE_CODE_LOG }.single()
        assertThat(warning.metadata).containsAllEntriesOf(
            mapOf<String, Any>("chargeCodeKey" to "dhl-xk", "chargeCount" to 2, "amounts" to "7.50 USD, 3.00 CAD").withLogKeys(),
        )
    }

    @Test
    fun `an unmapped charge code with a zero amount is not warned about`() {
        val freight = chargeComponent("WW Express", code = "FRT 007", amountMinor = 0L, category = Unknown)
        val mismatch = incompleteChargeBreakdown(Incomplete.Outcome.LINE_ITEMS_MISMATCH, gapMinor = 2000L, components = listOf(freight))

        report(
            feed = UPS_EDI,
            objects = listOf(
                parsed(
                    charges = listOf(
                        charge("875384370001", breakdown = mismatch),
                        charge("875384370002", breakdown = COMPLETE_CHARGE_BREAKDOWN),
                    ),
                ),
            ),
        )

        assertThat(TestWarningAppender.takeLastEntriesContaining { it.message == UNMAPPED_CHARGE_CODE_LOG }).isEmpty()
    }

    @Test
    fun `an object with no charge groups records no charge counts`() {
        report(objects = listOf(parsed()))

        assertThatMetric(DtfInvoiceChargeProcessedMetric).withAnyLabels().recordedNoMetrics()
        assertThatMetric(DtfInvoiceChargeAmountMetric).withAnyLabels().recordedNoMetrics()
        assertThatMetric(DtfInvoiceChargeDiscardReasonMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `a group failing several checks counts each of its distinct reasons once`() {
        report(
            objects = listOf(
                parsed(
                    discardedGroups = listOf(
                        discarded(MIXED_CURRENCIES),
                        discarded(MIXED_CURRENCIES, MixedInvoiceDate(setOf(LocalDate(2026, 7, 21), LocalDate(2026, 7, 22)))),
                        discarded(RowRejected(listOf(5)), MixedAccountNumber(setOf("231838072", "999999999"))),
                        discarded(AmountOverflow),
                    ),
                ),
            ),
        )

        assertChargeProcessed(ChargeOutcome.DISCARDED, 4)
        assertDiscardReason(MetricDiscardReason.MIXED_CURRENCY, 2)
        assertDiscardReason(MetricDiscardReason.MIXED_INVOICE_DATE, 1)
        assertDiscardReason(MetricDiscardReason.BAD_INVOICE_DATA, 1)
        assertDiscardReason(MetricDiscardReason.MIXED_ACCOUNT_NUMBER, 1)
        assertDiscardReason(MetricDiscardReason.AMOUNT_OVERFLOW, 1)
    }

    @Test
    fun `a discarded group warns once naming every reason and only the values that disagreed`() {
        report(
            objects = listOf(
                parsed(
                    discardedGroups = listOf(
                        discarded(
                            MixedInvoiceDate(setOf(LocalDate(2026, 7, 22), LocalDate(2026, 7, 21))),
                            MixedAccountNumber(setOf("999999999", "231838072")),
                        ),
                    ),
                ),
            ),
        )

        val warnings = TestWarningAppender.takeLastEntriesContaining { it.message == DISCARDED_CHARGE_LOG }
        assertThat(warnings).hasSize(1)
        with(warnings.single().metadata) {
            assertThat(this).containsAllEntriesOf(
                mapOf<String, Any>(
                    "carrierInvoiceId" to CHARGE_KEY.carrierInvoiceId,
                    "rowNumbers" to "2, 3",
                    "reasons" to "MIXED_INVOICE_DATE, MIXED_ACCOUNT_NUMBER",
                    "invoiceDates" to "2026-07-21, 2026-07-22",
                    "accountNumbers" to "231838072, 999999999",
                ).withLogKeys(),
            )
            assertThat(this).doesNotContainKeys(
                CustomLogDetails.key("currencies"),
                CustomLogDetails.key("rejectedRowNumbers"),
            )
        }
    }

    @Test
    fun `each cost write outcome is counted under its own label`() {
        report(
            objects = listOf(
                parsed(
                    write = completed(
                        inserted = 3,
                        skippedDuplicateCharge = 2,
                        skippedAlreadyCosted = 1,
                        skippedIncompleteBreakdown = 4,
                    ),
                ),
            ),
        )

        assertCostWritten(CostOutcome.INSERTED, 3)
        assertCostWritten(CostOutcome.SKIPPED_DUPLICATE_CHARGE, 2)
        assertCostWritten(CostOutcome.SKIPPED_ALREADY_COSTED, 1)
        assertCostWritten(CostOutcome.SKIPPED_INCOMPLETE_BREAKDOWN, 4)
    }

    @Test
    fun `the file log says what the run did with the file and why it was kept`() {
        report(
            objects = listOf(
                parsed(moveOutcome = MOVED_TO_PROCESSED),
                parsed(moveOutcome = DtfInvoiceMoveOutcome.Retained(DtfInvoiceRetainedReason.REJECTED_ROWS)),
                parsed(moveOutcome = DtfInvoiceMoveOutcome.Moved(DtfInvoiceMoveDestination.FAILED)),
                parsed(moveOutcome = DtfInvoiceMoveOutcome.MoveFailed(IllegalStateException("denied"))),
            ),
        )

        val fileLogs = TestInfoAppender.takeLastEntriesContaining { it.message == PARSED_FILE_LOG }.map { it.metadata }
        assertThat(fileLogs)
            .extracting({ it[CustomLogDetails.key("moveOutcome")] }, { it[CustomLogDetails.key("retainedReason")] })
            .containsExactlyInAnyOrder(
                tuple("PROCESSED", ""),
                tuple("RETAINED", "REJECTED_ROWS"),
                tuple("MOVED_TO_FAILED", ""),
                tuple("MOVE_FAILED", ""),
            )
        assertThat(fileLogs.map { it[CustomLogDetails.key("lastModified")] })
            .containsOnly(DateTime.parse("2026-09-03T00:00:00Z").toString())
    }

    @Test
    fun `moving a file to failed warns with the unresolved charges it gave up on`() {
        report(
            objects = listOf(
                parsed(
                    write = completed(
                        inserted = 1,
                        chargesNoMatchingShipment = 2,
                        chargesMatchedMultipleShipments = 1,
                        chargesMatchedNonSwf = 3,
                    ),
                    moveOutcome = DtfInvoiceMoveOutcome.Moved(DtfInvoiceMoveDestination.FAILED),
                ),
                parsed(write = completed(inserted = 1), moveOutcome = MOVED_TO_PROCESSED),
            ),
        )

        val warnings = TestWarningAppender.takeLastEntriesContaining { it.message == MOVED_TO_FAILED_LOG }
        assertThat(warnings).hasSize(1)
        assertThat(warnings.single().metadata).containsAllEntriesOf(
            mapOf<String, Any>(
                "key" to OBJECT_KEY,
                "lastModified" to DateTime.parse("2026-09-03T00:00:00Z").toString(),
                "chargesNoMatchingShipment" to 2,
                "chargesMatchedMultipleShipments" to 1,
                "chargesMatchedUnexpectedCarrier" to 0,
                "chargesMatchedNonSwf" to 3,
            ).withLogKeys(),
        )
    }

    @Test
    fun `an object ingested while the feed is PARSE_ONLY records no cost write or unresolved counts`() {
        report(objects = listOf(parsedWhileParseOnly()))

        assertThatMetric(DtfInvoiceCostWrittenMetric).withAnyLabels().recordedNoMetrics()
        assertThatMetric(DtfInvoiceChargeUnresolvedShipmentMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `each unresolved reason is counted under its own label`() {
        report(
            objects = listOf(
                parsed(
                    write = completed(
                        chargesNoMatchingShipment = 2,
                        chargesMatchedUnexpectedCarrier = 1,
                        chargesMatchedMultipleShipments = 5,
                        chargesMatchedNonSwf = 3,
                    ),
                ),
            ),
        )

        assertUnresolved(UnresolvedShipmentReason.NO_MATCHING_SHIPMENT, 2)
        assertUnresolved(UnresolvedShipmentReason.MATCHED_UNEXPECTED_CARRIER, 1)
        assertUnresolved(UnresolvedShipmentReason.MATCHED_MULTIPLE_SHIPMENTS, 5)
        assertUnresolved(UnresolvedShipmentReason.MATCHED_NON_SWF, 3)
    }

    @Test
    fun `an object whose charges all resolved records no unresolved counts`() {
        report(objects = listOf(parsed(write = completed(inserted = 1))))

        assertThatMetric(DtfInvoiceChargeUnresolvedShipmentMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `an object that failed to persist records no unresolved counts`() {
        report(objects = listOf(parsed(write = DtfInvoiceCostWrite.Failed(IllegalStateException("crdb is down")))))

        assertThatMetric(DtfInvoiceChargeUnresolvedShipmentMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `the outcomes partition the unprocessed objects the run read`() {
        val objects = parsedObjects(3, MOVED_TO_PROCESSED) +
            parsedObjects(4, DtfInvoiceMoveOutcome.Moved(DtfInvoiceMoveDestination.FAILED)) +
            parsedObjects(2, DtfInvoiceMoveOutcome.MoveFailed(IllegalStateException("access denied"))) +
            parsedObjects(1, DtfInvoiceMoveOutcome.Retained(DtfInvoiceRetainedReason.REJECTED_ROWS)) +
            unrecognizedLayout() +
            failed(DtfInvoiceObjectFailureStage.FETCH)

        report(objects = objects)

        assertListed(ListedOutcome.PROCESSED, 3)
        assertListed(ListedOutcome.MOVED_TO_FAILED, 4)
        assertListed(ListedOutcome.MOVE_FAILED, 2)
        assertRetained(DtfInvoiceRetainedReason.REJECTED_ROWS, 1)
        assertRetained(DtfInvoiceRetainedReason.UNRECOGNIZED_LAYOUT, 1)
        assertRetained(DtfInvoiceRetainedReason.FETCH_FAILED, 1)
    }

    @Test
    fun `a feed whose prefix could not be listed is counted apart from a healthy run`() {
        report(listFailure = IllegalStateException("s3 is down"))

        assertFeedRun(FEDEX_US_CA, FeedRunOutcome.LIST_FAILED).recordedNoOtherMetrics()
        assertThatMetric(DtfInvoiceObjectListedMetric).withAnyLabels().recordedNoMetrics()
        assertThatMetric(DtfInvoiceObjectProcessedMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `a feed with no unprocessed objects records no listing counts`() {
        report()

        assertThatMetric(DtfInvoiceObjectListedMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `each feed is counted under its own label`() {
        report(feed = DHL_DUTY_INVOICES, objects = listOf(parsed()))
        report(feed = UPS_EDI, listFailure = IllegalStateException("s3 is down"))

        assertFeedRun(DHL_DUTY_INVOICES, FeedRunOutcome.OK)
        assertFeedRun(UPS_EDI, FeedRunOutcome.LIST_FAILED)
        assertThatMetric(DtfInvoiceObjectProcessedMetric)
            .withLabels(FEED withValue DHL_DUTY_INVOICES, OBJECT_OUTCOME withValue ObjectOutcome.SUCCESS)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    private fun summaryLog(): Map<String, Any> =
        TestInfoAppender.takeLastEntryContaining { it.message == FEED_SUMMARY_LOG }!!.metadata

    private fun parsed(
        write: DtfInvoiceCostWrite = completed(),
        moveOutcome: DtfInvoiceMoveOutcome = MOVED_TO_PROCESSED,
        charges: List<DtfCarrierInvoiceCharge> = listOf(),
        rowsParsed: Int = 0,
        skipped: List<Skipped> = listOf(),
        rejected: List<Rejected> = listOf(),
        discardedGroups: List<DtfInvoiceDiscardedGroup> = listOf(),
    ): DtfInvoiceObjectResult.Parsed = DtfInvoiceObjectResult.Parsed(
        key = OBJECT_KEY,
        sizeBytes = 1_024L,
        lastModified = DateTime.parse("2026-09-03T00:00:00Z"),
        parse = DtfInvoiceFileParse.Parsed(
            charges = charges,
            rowsParsed = rowsParsed,
            skipped = skipped,
            rejected = rejected,
            discardedGroups = discardedGroups,
        ),
        write = write,
        moveOutcome = moveOutcome,
    )

    private fun parsedWhileParseOnly(): DtfInvoiceObjectResult.Parsed =
        parsed(write = DtfInvoiceCostWrite.PersistenceDisabled, moveOutcome = DtfInvoiceMoveOutcome.Retained(PERSISTENCE_DISABLED))

    private fun failed(
        stage: DtfInvoiceObjectFailureStage = DtfInvoiceObjectFailureStage.FETCH,
    ): DtfInvoiceObjectResult.Failed = DtfInvoiceObjectResult.Failed(
        key = OBJECT_KEY,
        stage = stage,
        cause = IllegalStateException("boom"),
    )

    private fun report(
        feed: DtfInvoiceFeed = FEDEX_US_CA,
        mode: DtfInvoiceFeedMode = DtfInvoiceFeedMode.ENABLED,
        listFailure: Throwable? = null,
        objects: List<DtfInvoiceObjectResult> = listOf(),
    ) {
        val reporter = DtfInvoiceFeedReporter(feed, mode)
        for (objectResult in objects) { reporter.report(objectResult) }
        reporter.finish(listFailure)
    }

    private fun reporter(
        mode: DtfInvoiceFeedMode = DtfInvoiceFeedMode.ENABLED,
    ): DtfInvoiceFeedReporter = DtfInvoiceFeedReporter(FEDEX_US_CA, mode)

    private fun assertFeedRun(
        feed: DtfInvoiceFeed,
        outcome: FeedRunOutcome,
        mode: DtfInvoiceFeedMode = DtfInvoiceFeedMode.ENABLED,
    ): CounterAssert<DtfInvoiceFeedRunMetric, Long> = assertThatMetric(DtfInvoiceFeedRunMetric)
        .withLabels(FEED withValue feed, FEED_RUN_MODE withValue mode, FEED_RUN_OUTCOME withValue outcome)
        .hasCountOf(1)

    private fun assertRetained(reason: DtfInvoiceRetainedReason, count: Int): CounterAssert<DtfInvoiceObjectListedMetric, Long> =
        assertThatMetric(DtfInvoiceObjectListedMetric)
            .withLabels(
                FEED withValue FEDEX_US_CA,
                LISTED_OUTCOME withValue ListedOutcome.RETAINED,
                RETAINED_REASON withValue reason,
            )
            .hasCountOf(count)

    private fun assertListed(outcome: ListedOutcome, count: Int): CounterAssert<DtfInvoiceObjectListedMetric, Long> =
        assertThatMetric(DtfInvoiceObjectListedMetric)
            .withLabels(FEED withValue FEDEX_US_CA, LISTED_OUTCOME withValue outcome)
            .hasCountOf(count)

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

    private fun assertCostWritten(outcome: CostOutcome, count: Int): CounterAssert<DtfInvoiceCostWrittenMetric, Long> =
        assertThatMetric(DtfInvoiceCostWrittenMetric)
            .withLabels(FEED withValue FEDEX_US_CA, COST_OUTCOME withValue outcome)
            .hasCountOf(count)

    private fun assertUnresolved(
        reason: UnresolvedShipmentReason,
        count: Int,
    ): CounterAssert<DtfInvoiceChargeUnresolvedShipmentMetric, Long> =
        assertThatMetric(DtfInvoiceChargeUnresolvedShipmentMetric)
            .withLabels(FEED withValue FEDEX_US_CA, UNRESOLVED_REASON withValue reason)
            .hasCountOf(count)

    private fun assertChargeProcessed(outcome: ChargeOutcome, count: Int): CounterAssert<DtfInvoiceChargeProcessedMetric, Long> =
        assertThatMetric(DtfInvoiceChargeProcessedMetric)
            .withLabels(FEED withValue FEDEX_US_CA, CHARGE_OUTCOME withValue outcome)
            .hasCountOf(count)

    private fun assertDiscardReason(reason: MetricDiscardReason, count: Int): CounterAssert<DtfInvoiceChargeDiscardReasonMetric, Long> =
        assertThatMetric(DtfInvoiceChargeDiscardReasonMetric)
            .withLabels(FEED withValue FEDEX_US_CA, DISCARD_REASON withValue reason)
            .hasCountOf(count)

    private fun assertChargeBreakdownOutcome(
        outcome: ChargeBreakdownOutcome,
        count: Int,
    ): CounterAssert<DtfInvoiceChargeBreakdownMetric, Long> =
        assertThatMetric(DtfInvoiceChargeBreakdownMetric)
            .withLabels(FEED withValue FEDEX_US_CA, CHARGE_BREAKDOWN_OUTCOME withValue outcome)
            .hasCountOf(count)

    private fun incompleteChargeBreakdown(
        outcome: Incomplete.Outcome,
        gapMinor: Long? = 100L,
        components: List<DtfInvoiceChargeComponent> = listOf(),
    ): Incomplete = Incomplete(
        outcome = outcome,
        rows = listOf(DtfInvoiceRowChargeComponents(rowNumber = 2, components = components)),
        gapMinor = gapMinor,
    )

    private fun unclassifiedBreakdown(vararg components: DtfInvoiceChargeComponent): Incomplete = incompleteChargeBreakdown(
        outcome = Incomplete.Outcome.UNCLASSIFIED,
        gapMinor = components.filter { it.category == Unknown }.sumOf { it.amountMinor },
        components = components.toList(),
    )

    private fun discarded(vararg discardReasons: DtfInvoiceDiscardReason): DtfInvoiceDiscardedGroup =
        DtfInvoiceDiscardedGroup(chargeKey = CHARGE_KEY, rowNumbers = listOf(2, 3), discardReasons = discardReasons.toList())

    private fun rejected(
        rowNumber: Int,
        rejectionReasons: Set<DtfInvoiceRowRejectionReason>,
        chargeKey: DtfInvoiceChargeKey? = CHARGE_KEY,
    ): Rejected = Rejected(
        rowNumber = rowNumber,
        failureReasons = rejectionReasons.map { it.name },
        rejectionReasons = rejectionReasons,
        chargeKey = chargeKey,
    )

    private fun assertRejectionReason(reason: MetricRejectionReason, count: Int): CounterAssert<DtfInvoiceRowRejectionReasonMetric, Long> =
        assertThatMetric(DtfInvoiceRowRejectionReasonMetric)
            .withLabels(FEED withValue FEDEX_US_CA, REJECTION_REASON withValue reason)
            .hasCountOf(count)

    private fun assertRowProcessed(outcome: RowOutcome, count: Int): CounterAssert<DtfInvoiceRowProcessedMetric, Long> =
        assertThatMetric(DtfInvoiceRowProcessedMetric)
            .withLabels(FEED withValue FEDEX_US_CA, ROW_OUTCOME withValue outcome)
            .hasCountOf(count)

    private fun assertObjectProcessed(outcome: ObjectOutcome, count: Int) {
        assertThatMetric(DtfInvoiceObjectProcessedMetric)
            .withLabels(FEED withValue FEDEX_US_CA, OBJECT_OUTCOME withValue outcome)
            .hasCountOf(count)
    }

    private fun parsedObjects(count: Int, moveOutcome: DtfInvoiceMoveOutcome): List<DtfInvoiceObjectResult> =
        List(count) { parsed(moveOutcome = moveOutcome) }

    private fun unrecognizedLayout(): DtfInvoiceObjectResult.UnrecognizedLayout =
        DtfInvoiceObjectResult.UnrecognizedLayout(key = OBJECT_KEY, mismatches = listOf())

    private fun charge(
        trackingCode: String,
        netChargeAmountMinor: Long = 2000L,
        invoiceCurrency: CurrencyUnit = CurrencyUnit.USD,
        breakdown: DtfInvoiceChargeBreakdown = DtfInvoiceChargeBreakdown.NotComputed,
    ): DtfCarrierInvoiceCharge = DtfCarrierInvoiceCharge(
        feed = FEDEX_US_CA,
        carrierInvoiceId = "260400001",
        invoiceDate = LocalDate(2026, 8, 19),
        trackingCode = trackingCode,
        accountNumber = "208232737",
        netChargeAmountMinor = netChargeAmountMinor,
        invoiceCurrency = invoiceCurrency,
        breakdown = breakdown,
    )
}
