package com.faire.shipping.dtf_invoices.service

import com.faire.common.Token
import com.faire.common.TokenType.DTF_INVOICE_TRACKING_CODE_COST
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogLevel
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.session.TestWriteModeAdjudicatorModule
import com.faire.shipments.DtfInvoiceCostBreakdownTotals
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.dtf_invoices.persistence.entities.DbDtfInvoiceTrackingCodeCost
import com.faire.shipping.dtf_invoices.persistence.entities.DbDtfInvoiceTrackingCodeCostChargeDetailsTable
import com.faire.shipping.dtf_invoices.persistence.entities.DbDtfInvoiceTrackingCodeCostTable
import com.faire.shipping.dtf_invoices.persistence.entities.DtfInvoiceCostChargeDetails
import com.faire.shipping.dtf_invoices.persistence.entities.DtfInvoiceCostDuty
import com.faire.shipping.dtf_invoices.persistence.entities.DtfInvoiceCostFee
import com.faire.shipping.dtf_invoices.persistence.entities.DtfInvoiceCostPublishingTestModule
import com.faire.shipping.dtf_invoices.persistence.entities.DtfInvoiceCostTax
import com.faire.shipping.dtf_invoices.persistence.entities.ShippingDtfInvoiceCostEntitiesModule
import com.faire.shipping.dtf_invoices.persistence.queries.DtfInvoiceTrackingCodeCostQueries
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.FEDEX_US_CA
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.UPS_EDI
import com.faire.test.FaireTestRule
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.joda.time.LocalDate
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Duration

private const val CARRIER_INVOICE_ID = "260276142"
private const val TRACKING_CODE = "794657894653"
private const val OTHER_TRACKING_CODE = "794657894654"
private const val ACCOUNT_NUMBER = "123456789"
private const val OBJECT_KEY = "files/invoices/csvs/fedex/us_cad/fedex.csv"
private const val STORED_LOG = "Stored DTF carrier invoice cost"
private const val ALREADY_COSTED_LOG =
    "DTF carrier invoice charge was not stored because its shipment already has a different cost"
private const val UNRESOLVED_LOG = "DTF carrier invoice charge did not resolve to a shipment"
private val INVOICE_DATE = LocalDate(2026, 9, 3)
private val COMPLETE_BREAKDOWN = DtfInvoiceChargeBreakdown.Complete(
    duties = listOf(DtfInvoiceChargeDuty(code = "GOV 201", name = "Duty Amount", amountMinor = 1000L)),
    taxes = listOf(
        DtfInvoiceChargeTax(code = "GOV 205", name = "Value Added Tax", amountMinor = 400L),
        DtfInvoiceChargeTax(code = null, name = "Excise Tax", amountMinor = 85L),
    ),
    fees = listOf(
        DtfInvoiceChargeFee(
            code = "BRK 405",
            name = "Disbursement Fee",
            amountMinor = 150L,
            category = DtfInvoiceChargeCategory.Fee.Disbursement,
        ),
        DtfInvoiceChargeFee(code = null, name = "Storage Fee", amountMinor = 50L, category = DtfInvoiceChargeCategory.Fee.Standard),
    ),
)
private val COMPLETE_BREAKDOWN_CHARGE_DETAILS = DtfInvoiceCostChargeDetails(
    fees = listOf(
        DtfInvoiceCostFee(code = "BRK 405", name = "Disbursement Fee", amountMinor = 150L),
        DtfInvoiceCostFee(code = null, name = "Storage Fee", amountMinor = 50L),
    ),
    duties = listOf(DtfInvoiceCostDuty(code = "GOV 201", name = "Duty Amount", amountMinor = 1000L)),
    taxes = listOf(
        DtfInvoiceCostTax(code = "GOV 205", name = "Value Added Tax", amountMinor = 400L),
        DtfInvoiceCostTax(code = null, name = "Excise Tax", amountMinor = 85L),
    ),
)

@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceTrackingCodeCostWriterTest {
    @get:Rule
    val rule: FaireTestRule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            ShippingDtfInvoiceCostEntitiesModule,
            DtfInvoiceCostPublishingTestModule,
            ShippingCrdbSchemaSuppressionsModule,
            TestWriteModeAdjudicatorModule,
        )
        .build()

    @Inject
    private lateinit var writer: DtfInvoiceTrackingCodeCostWriter

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Before
    fun setUp() {
        Logger.addExternalLoggerFactory(TestInfoAppender.getFactory(), TestWarningAppender.getFactory())
        TestInfoAppender.reset()
        TestWarningAppender.reset()
    }

    @Test
    fun `inserts one cost per resolved charge`() {
        val first = Token.generate<SHIPMENT>()
        val second = Token.generate<SHIPMENT>()

        val result = writer.write(
            objectKey = OBJECT_KEY,
            charges = listOf(charge(), charge(trackingCode = OTHER_TRACKING_CODE, carrierInvoiceId = "260400001")),
            shipmentResolutionsByTrackingCode = mapOf(
                TRACKING_CODE to resolved(first),
                OTHER_TRACKING_CODE to resolved(second),
            ),
            storeChargeBreakdowns = false,
        )

        assertThat(result).isEqualTo(completed(inserted = 2))
        assertThat(stored().map { it.shipmentToken }).containsExactlyInAnyOrder(first, second)
        with(stored(first)) {
            assertThat(invoiceFeed).isEqualTo(FEDEX_US_CA.name)
            assertThat(carrier).isEqualTo(ShipmentCarrier.FEDEX)
            assertThat(carrierInvoiceId).isEqualTo(CARRIER_INVOICE_ID)
            assertThat(invoiceDate).isEqualTo(INVOICE_DATE)
            assertThat(trackingCode).isEqualTo(TRACKING_CODE)
            assertThat(accountNumber).isEqualTo(ACCOUNT_NUMBER)
            assertThat(netChargeAmountMinor).isEqualTo(1685L)
            assertThat(invoiceCurrency).isEqualTo(CurrencyUnit.USD)
        }
    }

    @Test
    fun `a complete breakdown's totals and fee details are stored with its cost when breakdowns are stored`() {
        val shipmentToken = Token.generate<SHIPMENT>()

        writer.write(
            objectKey = OBJECT_KEY,
            charges = listOf(charge(breakdown = COMPLETE_BREAKDOWN)),
            shipmentResolutionsByTrackingCode = mapOf(TRACKING_CODE to resolved(shipmentToken)),
            storeChargeBreakdowns = true,
        )

        assertThat(stored(shipmentToken).breakdownTotals).isEqualTo(
            DtfInvoiceCostBreakdownTotals(
                dutiesAmountMinor = 1000L,
                taxesAmountMinor = 485L,
                feesAmountMinor = 200L,
                disbursementFeesAmountMinor = 150L,
            ),
        )
        assertThat(storedChargeDetails(shipmentToken)).isEqualTo(COMPLETE_BREAKDOWN_CHARGE_DETAILS)
    }

    @Test
    fun `a complete breakdown's totals and fee details are not stored unless breakdowns are stored`() {
        val shipmentToken = Token.generate<SHIPMENT>()

        writer.write(
            objectKey = OBJECT_KEY,
            charges = listOf(charge(breakdown = COMPLETE_BREAKDOWN)),
            shipmentResolutionsByTrackingCode = mapOf(TRACKING_CODE to resolved(shipmentToken)),
            storeChargeBreakdowns = false,
        )

        assertThat(stored(shipmentToken).breakdownTotals).isNull()
        assertThat(storedChargeDetails(shipmentToken)).isNull()
    }

    @Test
    fun `a charge with an incomplete breakdown writes no row and is counted`() {
        val unclassified = Token.generate<SHIPMENT>()
        val unresolvedTrackingCode = "1Z999AA10123456784"

        val result = writer.write(
            objectKey = OBJECT_KEY,
            charges = listOf(
                charge(breakdown = incompleteBreakdown(DtfInvoiceChargeBreakdown.Incomplete.Outcome.UNCLASSIFIED)),
                charge(
                    trackingCode = unresolvedTrackingCode,
                    breakdown = incompleteBreakdown(DtfInvoiceChargeBreakdown.Incomplete.Outcome.LINE_ITEMS_MISMATCH),
                ),
            ),
            shipmentResolutionsByTrackingCode = mapOf(TRACKING_CODE to resolved(unclassified)),
            storeChargeBreakdowns = true,
        )

        assertThat(result).isEqualTo(completed(skippedIncompleteBreakdown = 2))
        assertThat(stored()).isEmpty()
    }

    @Test
    fun `later charges for a shipment are held behind an earlier charge with an incomplete breakdown`() {
        val held = Token.generate<SHIPMENT>()
        val other = Token.generate<SHIPMENT>()

        val result = writer.write(
            objectKey = OBJECT_KEY,
            charges = listOf(
                charge(breakdown = incompleteBreakdown(DtfInvoiceChargeBreakdown.Incomplete.Outcome.UNCLASSIFIED)),
                charge(carrierInvoiceId = "260400001", breakdown = COMPLETE_BREAKDOWN),
                charge(trackingCode = OTHER_TRACKING_CODE, carrierInvoiceId = "260400001"),
            ),
            shipmentResolutionsByTrackingCode = mapOf(
                TRACKING_CODE to resolved(held),
                OTHER_TRACKING_CODE to resolved(other),
            ),
            storeChargeBreakdowns = true,
        )

        assertThat(result).isEqualTo(completed(inserted = 1, skippedIncompleteBreakdown = 2))
        assertThat(stored().map { it.shipmentToken }).containsExactly(other)
    }

    @Test
    fun `a charge whose breakdown was not computed stores its cost without totals or fee details`() {
        val notComputed = Token.generate<SHIPMENT>()

        val result = writer.write(
            objectKey = OBJECT_KEY,
            charges = listOf(charge()),
            shipmentResolutionsByTrackingCode = mapOf(TRACKING_CODE to resolved(notComputed)),
            storeChargeBreakdowns = true,
        )

        assertThat(result).isEqualTo(completed(inserted = 1))
        assertThat(stored(notComputed).breakdownTotals).isNull()
        assertThat(storedChargeDetails(notComputed)).isNull()
    }

    @Test
    fun `a charge stored once its breakdown is complete keeps first-wins for its shipment`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        val resolutions = mapOf(TRACKING_CODE to resolved(shipmentToken))
        writer.write(
            objectKey = OBJECT_KEY,
            charges = listOf(charge(breakdown = incompleteBreakdown(DtfInvoiceChargeBreakdown.Incomplete.Outcome.UNCLASSIFIED))),
            shipmentResolutionsByTrackingCode = resolutions,
            storeChargeBreakdowns = true,
        )

        val result = writer.write(
            objectKey = OBJECT_KEY,
            charges = listOf(charge(breakdown = COMPLETE_BREAKDOWN)),
            shipmentResolutionsByTrackingCode = resolutions,
            storeChargeBreakdowns = true,
        )

        assertThat(result).isEqualTo(completed(inserted = 1))
        assertThat(storedChargeDetails(shipmentToken)).isEqualTo(COMPLETE_BREAKDOWN_CHARGE_DETAILS)
    }

    @Test
    fun `a re-read never fills in the totals or fee details of a cost stored without them`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        val resolutions = mapOf(TRACKING_CODE to resolved(shipmentToken))
        writer.write(OBJECT_KEY, listOf(charge()), resolutions, storeChargeBreakdowns = false)

        clock.advance(Duration.ofMinutes(1))
        val result = writer.write(
            objectKey = OBJECT_KEY,
            charges = listOf(charge(breakdown = COMPLETE_BREAKDOWN)),
            shipmentResolutionsByTrackingCode = resolutions,
            storeChargeBreakdowns = true,
        )

        assertThat(result).isEqualTo(completed(skippedDuplicateCharge = 1))
        with(stored(shipmentToken)) {
            assertThat(breakdownTotals).isNull()
            assertThat(version).isEqualTo(0L)
        }
        assertThat(storedChargeDetails(shipmentToken)).isNull()
    }

    @Test
    fun `a re-read of a cost stored with its breakdown writes no second fee details`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        val resolutions = mapOf(TRACKING_CODE to resolved(shipmentToken))
        writer.write(OBJECT_KEY, listOf(charge(breakdown = COMPLETE_BREAKDOWN)), resolutions, storeChargeBreakdowns = true)

        val result = writer.write(
            objectKey = OBJECT_KEY,
            charges = listOf(charge(breakdown = COMPLETE_BREAKDOWN)),
            shipmentResolutionsByTrackingCode = resolutions,
            storeChargeBreakdowns = true,
        )

        assertThat(result).isEqualTo(completed(skippedDuplicateCharge = 1))
        assertThat(storedChargeDetails(shipmentToken)).isEqualTo(COMPLETE_BREAKDOWN_CHARGE_DETAILS)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `each stored cost is logged with its object key, shipment token and cost token`() {
        val shipmentToken = Token.generate<SHIPMENT>()

        writer.write(OBJECT_KEY, listOf(charge()), mapOf(TRACKING_CODE to resolved(shipmentToken)), storeChargeBreakdowns = false)

        val storedLog = TestInfoAppender.takeLastEntriesContaining { it.message == STORED_LOG }.single().metadata
        assertThat(storedLog).containsAllEntriesOf(
            mapOf<String, Any>(
                "key" to OBJECT_KEY,
                "carrierInvoiceId" to CARRIER_INVOICE_ID,
                "trackingCode" to TRACKING_CODE,
                "shipmentToken" to shipmentToken.id,
                "costToken" to stored(shipmentToken).token.id,
            ).withLogKeys(),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `re-ingesting the same object writes nothing the second time`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        val resolutions = mapOf(TRACKING_CODE to resolved(shipmentToken))
        writer.write(OBJECT_KEY, listOf(charge()), resolutions, storeChargeBreakdowns = false)
        val afterFirstRun = stored(shipmentToken).let { it.version to it.updatedAt }

        TestInfoAppender.reset()
        TestWarningAppender.reset()
        clock.advance(Duration.ofMinutes(1))
        val result = writer.write(OBJECT_KEY, listOf(charge()), resolutions, storeChargeBreakdowns = false)

        assertThat(result).isEqualTo(completed(skippedDuplicateCharge = 1))
        with(stored(shipmentToken)) {
            assertThat(version).isEqualTo(afterFirstRun.first)
            assertThat(updatedAt).isEqualTo(afterFirstRun.second)
        }
        assertThat(TestInfoAppender.takeMessages()).doesNotContain(STORED_LOG)
        assertThat(TestWarningAppender.takeMessages()).doesNotContain(ALREADY_COSTED_LOG)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `a different later charge for the same shipment leaves the stored row untouched`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        writer.write(OBJECT_KEY, listOf(charge()), mapOf(TRACKING_CODE to resolved(shipmentToken)), storeChargeBreakdowns = false)

        clock.advance(Duration.ofMinutes(1))
        val result = writer.write(
            objectKey = OBJECT_KEY,
            charges = listOf(
                charge(
                    feed = UPS_EDI,
                    carrierInvoiceId = "2161753295",
                    trackingCode = OTHER_TRACKING_CODE,
                    netChargeAmountMinor = 9999L,
                ),
            ),
            shipmentResolutionsByTrackingCode = mapOf(OTHER_TRACKING_CODE to resolved(shipmentToken)),
            storeChargeBreakdowns = false,
        )

        assertThat(result).isEqualTo(completed(skippedAlreadyCosted = 1))
        with(stored(shipmentToken)) {
            assertThat(invoiceFeed).isEqualTo(FEDEX_US_CA.name)
            assertThat(carrierInvoiceId).isEqualTo(CARRIER_INVOICE_ID)
            assertThat(trackingCode).isEqualTo(TRACKING_CODE)
            assertThat(netChargeAmountMinor).isEqualTo(1685L)
            assertThat(version).isEqualTo(0L)
        }
        assertThat(alreadyCostedWarning()).containsAllEntriesOf(
            mapOf<String, Any>(
                "key" to OBJECT_KEY,
                "carrierInvoiceId" to "2161753295",
                "trackingCode" to OTHER_TRACKING_CODE,
                "shipmentToken" to shipmentToken.id,
                "storedCarrierInvoiceId" to CARRIER_INVOICE_ID,
                "storedTrackingCode" to TRACKING_CODE,
                "storedNetChargeAmountMinor" to 1685L,
                "storedInvoiceCurrency" to "USD",
            ).withLogKeys(),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `the same invoice and tracking code at a different amount is a different charge`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        val resolutions = mapOf(TRACKING_CODE to resolved(shipmentToken))
        writer.write(OBJECT_KEY, listOf(charge()), resolutions, storeChargeBreakdowns = false)

        val result = writer.write(OBJECT_KEY, listOf(charge(netChargeAmountMinor = 1700L)), resolutions, storeChargeBreakdowns = false)

        assertThat(result).isEqualTo(completed(skippedAlreadyCosted = 1))
        assertThat(stored(shipmentToken).netChargeAmountMinor).isEqualTo(1685L)
        assertThat(alreadyCostedWarning()).containsAllEntriesOf(
            mapOf<String, Any>("storedNetChargeAmountMinor" to 1685L).withLogKeys(),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `two charges in one batch resolving to the same shipment keep the first`() {
        val shipmentToken = Token.generate<SHIPMENT>()

        val result = writer.write(
            objectKey = OBJECT_KEY,
            charges = listOf(
                charge(),
                charge(
                    carrierInvoiceId = "260400001",
                    trackingCode = OTHER_TRACKING_CODE,
                    netChargeAmountMinor = 9999L,
                ),
            ),
            shipmentResolutionsByTrackingCode = mapOf(
                TRACKING_CODE to resolved(shipmentToken),
                OTHER_TRACKING_CODE to resolved(shipmentToken),
            ),
            storeChargeBreakdowns = false,
        )

        assertThat(result).isEqualTo(completed(inserted = 1, skippedAlreadyCosted = 1))
        assertThat(stored(shipmentToken).carrierInvoiceId).isEqualTo(CARRIER_INVOICE_ID)
        assertThat(alreadyCostedWarning()).containsAllEntriesOf(
            mapOf<String, Any>(
                "carrierInvoiceId" to "260400001",
                "storedCarrierInvoiceId" to CARRIER_INVOICE_ID,
            ).withLogKeys(),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `charges in one object for a shipment that already has a cost are each compared against the stored row`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        val resolutions = mapOf(TRACKING_CODE to resolved(shipmentToken))
        writer.write(OBJECT_KEY, listOf(charge()), resolutions, storeChargeBreakdowns = false)

        val result = writer.write(
            objectKey = OBJECT_KEY,
            charges = listOf(
                charge(carrierInvoiceId = "260400001", netChargeAmountMinor = 9999L),
                charge(carrierInvoiceId = "260400002", netChargeAmountMinor = 5000L),
            ),
            shipmentResolutionsByTrackingCode = resolutions,
            storeChargeBreakdowns = false,
        )

        assertThat(result).isEqualTo(completed(skippedAlreadyCosted = 2))
        assertThat(stored(shipmentToken).carrierInvoiceId).isEqualTo(CARRIER_INVOICE_ID)
        val warnings = TestWarningAppender.takeLastEntriesContaining { it.message == ALREADY_COSTED_LOG }
            .map { it.metadata }
        assertThat(warnings.map { it[CustomLogDetails.key("carrierInvoiceId")] })
            .containsExactlyInAnyOrder("260400001", "260400002")
        assertThat(warnings.map { it[CustomLogDetails.key("storedCarrierInvoiceId")] }).containsOnly(CARRIER_INVOICE_ID)
        assertThat(warnings.map { it[CustomLogDetails.key("storedNetChargeAmountMinor")] }).containsOnly(1685L)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `a re-read of the stored charge next to a new charge for its shipment is a duplicate`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        val resolutions = mapOf(TRACKING_CODE to resolved(shipmentToken))
        writer.write(OBJECT_KEY, listOf(charge()), resolutions, storeChargeBreakdowns = false)

        val result = writer.write(
            objectKey = OBJECT_KEY,
            charges = listOf(charge(carrierInvoiceId = "260400001", netChargeAmountMinor = 9999L), charge()),
            shipmentResolutionsByTrackingCode = resolutions,
            storeChargeBreakdowns = false,
        )

        assertThat(result).isEqualTo(completed(skippedDuplicateCharge = 1, skippedAlreadyCosted = 1))
        assertThat(alreadyCostedWarning()).containsAllEntriesOf(
            mapOf<String, Any>(
                "carrierInvoiceId" to "260400001",
                "storedCarrierInvoiceId" to CARRIER_INVOICE_ID,
            ).withLogKeys(),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `a charge with no matching shipment writes no row and is counted`() {
        val result = writer.write(
            objectKey = OBJECT_KEY,
            charges = listOf(charge(feed = UPS_EDI)),
            shipmentResolutionsByTrackingCode = mapOf(),
            storeChargeBreakdowns = false,
        )

        assertThat(result).isEqualTo(completed(chargesNoMatchingShipment = 1))
        assertThat(stored()).isEmpty()
        val warning = TestWarningAppender.takeLastEntriesContaining { it.message == UNRESOLVED_LOG }.single().metadata
        assertThat(warning).containsAllEntriesOf(
            mapOf<String, Any>("key" to OBJECT_KEY, "reason" to UnresolvedReason.NO_MATCHING_SHIPMENT.name).withLogKeys(),
        )
    }

    @Test
    fun `each unresolved reason is counted apart from the others`() {
        val result = writer.write(
            objectKey = OBJECT_KEY,
            charges = listOf(
                charge(feed = UPS_EDI),
                charge(feed = UPS_EDI, carrierInvoiceId = "2161753295", trackingCode = OTHER_TRACKING_CODE),
            ),
            shipmentResolutionsByTrackingCode = mapOf(
                TRACKING_CODE to DtfInvoiceShipmentResolution.CarrierMismatch,
                OTHER_TRACKING_CODE to DtfInvoiceShipmentResolution.NoMatch,
            ),
            storeChargeBreakdowns = false,
        )

        assertThat(result).isEqualTo(
            completed(chargesNoMatchingShipment = 1, chargesMatchedUnexpectedCarrier = 1),
        )
        assertThat(stored()).isEmpty()
    }

    @Test
    fun `a tracking code matching two shipments of the invoicing carrier writes no row and is counted`() {
        val result = writer.write(
            objectKey = OBJECT_KEY,
            charges = listOf(charge(feed = UPS_EDI)),
            shipmentResolutionsByTrackingCode = mapOf(TRACKING_CODE to DtfInvoiceShipmentResolution.Ambiguous),
            storeChargeBreakdowns = false,
        )

        assertThat(result).isEqualTo(completed(chargesMatchedMultipleShipments = 1))
        assertThat(stored()).isEmpty()
    }

    @Test
    fun `a tracking code matching only non Ship With Faire shipments writes no row and is counted`() {
        val result = writer.write(
            objectKey = OBJECT_KEY,
            charges = listOf(charge(feed = UPS_EDI)),
            shipmentResolutionsByTrackingCode = mapOf(TRACKING_CODE to DtfInvoiceShipmentResolution.NonSwf),
            storeChargeBreakdowns = false,
        )

        assertThat(result).isEqualTo(completed(chargesMatchedNonSwf = 1))
        assertThat(stored()).isEmpty()
    }

    private fun charge(
        feed: DtfInvoiceFeed = FEDEX_US_CA,
        carrierInvoiceId: String = CARRIER_INVOICE_ID,
        trackingCode: String = TRACKING_CODE,
        netChargeAmountMinor: Long = 1685L,
        breakdown: DtfInvoiceChargeBreakdown = DtfInvoiceChargeBreakdown.NotComputed,
    ): DtfCarrierInvoiceCharge = DtfCarrierInvoiceCharge(
        feed = feed,
        carrierInvoiceId = carrierInvoiceId,
        invoiceDate = INVOICE_DATE,
        trackingCode = trackingCode,
        accountNumber = ACCOUNT_NUMBER,
        netChargeAmountMinor = netChargeAmountMinor,
        invoiceCurrency = CurrencyUnit.USD,
        breakdown = breakdown,
    )

    private fun stored(): List<StoredCost> = transactor.callPrimary { session ->
        session.withoutIndexChecking {
            createYawnCriteria(DbDtfInvoiceTrackingCodeCostTable) {}.list().map { it.toStoredCost() }
        }
    }

    private fun stored(shipmentToken: Token<SHIPMENT>): StoredCost = transactor.callPrimary { session ->
        DtfInvoiceTrackingCodeCostQueries.findByShipmentTokens(session, listOf(shipmentToken))
            .getValue(shipmentToken)
            .toStoredCost()
    }

    private fun storedChargeDetails(shipmentToken: Token<SHIPMENT>): DtfInvoiceCostChargeDetails? {
        val costToken = stored(shipmentToken).token
        return transactor.callPrimary { session ->
            session.createYawnCriteria(DbDtfInvoiceTrackingCodeCostChargeDetailsTable) {
                addEq(it.dtfInvoiceTrackingCodeCostToken, costToken)
            }.list().singleOrNull()?.chargeDetails
        }
    }

    private data class StoredCost(
        val token: Token<DTF_INVOICE_TRACKING_CODE_COST>,
        val shipmentToken: Token<SHIPMENT>,
        val invoiceFeed: String,
        val carrier: ShipmentCarrier,
        val carrierInvoiceId: String,
        val invoiceDate: LocalDate,
        val trackingCode: String,
        val accountNumber: String,
        val netChargeAmountMinor: Long,
        val breakdownTotals: DtfInvoiceCostBreakdownTotals?,
        val invoiceCurrency: CurrencyUnit,
        val version: Long,
        val updatedAt: DateTime,
    )

    private fun DbDtfInvoiceTrackingCodeCost.toStoredCost(): StoredCost = StoredCost(
        token = token,
        shipmentToken = shipmentToken,
        invoiceFeed = invoiceFeed,
        carrier = carrier,
        carrierInvoiceId = carrierInvoiceId,
        invoiceDate = invoiceDate,
        trackingCode = trackingCode,
        accountNumber = accountNumber,
        netChargeAmountMinor = netChargeAmountMinor,
        breakdownTotals = breakdownTotals,
        invoiceCurrency = invoiceCurrency,
        version = version,
        updatedAt = updatedAt,
    )

    private fun alreadyCostedWarning(): Map<String, Any> =
        TestWarningAppender.takeLastEntriesContaining { it.message == ALREADY_COSTED_LOG }.single().metadata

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

    private fun incompleteBreakdown(outcome: DtfInvoiceChargeBreakdown.Incomplete.Outcome): DtfInvoiceChargeBreakdown.Incomplete =
        DtfInvoiceChargeBreakdown.Incomplete(outcome = outcome, rows = listOf(), gapMinor = 200L)

    private fun resolved(shipmentToken: Token<SHIPMENT>): DtfInvoiceShipmentResolution.Resolved =
        DtfInvoiceShipmentResolution.Resolved(shipmentToken)
}
