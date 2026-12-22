package com.faire.shipping.dtf_invoices.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.DTF_INVOICE_TRACKING_CODE_COST
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.session.TestWriteModeAdjudicatorModule
import com.faire.shipments.DtfInvoiceCostBreakdownTotals
import com.faire.shipments.DtfInvoiceTrackingCodeCostEvent
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.dtf_invoices.persistence.queries.DtfInvoiceTrackingCodeCostQueries
import com.faire.shipping.dtf_invoices.service.DtfCarrierInvoiceCharge
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeBreakdown
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeCategory
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeDuty
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeFee
import com.faire.shipping.dtf_invoices.service.DtfInvoiceChargeTax
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed.FEDEX_US_CA
import com.faire.shipping.dtf_invoices.service.DtfInvoiceShipmentResolution
import com.faire.shipping.dtf_invoices.service.DtfInvoiceTrackingCodeCostWriter
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.LocalDate
import org.junit.Rule
import org.junit.Test

private const val CARRIER_INVOICE_ID = "260276142"
private const val LATER_CARRIER_INVOICE_ID = "260400001"
private const val TRACKING_CODE = "794657894653"
private const val OTHER_TRACKING_CODE = "794657894654"
private const val ACCOUNT_NUMBER = "123456789"
private const val OBJECT_KEY = "files/invoices/csvs/fedex/us_cad/fedex.csv"
private const val NET_CHARGE_AMOUNT_MINOR = 1685L
private const val LATER_NET_CHARGE_AMOUNT_MINOR = 9999L
private val INVOICE_DATE = LocalDate(2026, 9, 3)
private val COMPLETE_BREAKDOWN = DtfInvoiceChargeBreakdown.Complete(
    duties = listOf(DtfInvoiceChargeDuty(code = "GOV 201", name = "Duty Amount", amountMinor = 1000L)),
    taxes = listOf(DtfInvoiceChargeTax(code = "GOV 205", name = "Value Added Tax", amountMinor = 485L)),
    fees = listOf(
        DtfInvoiceChargeFee(
            code = "BRK 405",
            name = "Disbursement Fee",
            amountMinor = 200L,
            category = DtfInvoiceChargeCategory.Fee.Disbursement,
        ),
    ),
)

@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceTrackingCodeCostEventTest {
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
    private lateinit var eventBus: TestEventBus

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Test
    fun `a stored cost publishes an event carrying every stored field`() {
        val shipmentToken = Token.generate<SHIPMENT>()

        write(shipmentToken, breakdown = COMPLETE_BREAKDOWN)

        val expectedToken = storedToken(shipmentToken)
        val events = costEvents()
        assertThat(events).containsExactly(
            DtfInvoiceTrackingCodeCostEvent(
                token = expectedToken,
                version = 0L,
                invoiceFeed = FEDEX_US_CA.name,
                carrier = ShipmentCarrier.FEDEX,
                carrierInvoiceId = CARRIER_INVOICE_ID,
                invoiceDate = "2026-09-03",
                trackingCode = TRACKING_CODE,
                accountNumber = ACCOUNT_NUMBER,
                netChargeAmountMinor = NET_CHARGE_AMOUNT_MINOR,
                invoiceCurrency = CurrencyUnit.USD,
                shipmentToken = shipmentToken,
                breakdownTotals = DtfInvoiceCostBreakdownTotals(
                    dutiesAmountMinor = 1000L,
                    taxesAmountMinor = 485L,
                    feesAmountMinor = 200L,
                    disbursementFeesAmountMinor = 200L,
                ),
            ),
        )
        assertThat(events.single().shardingKey()).isEqualTo(expectedToken.id)
    }

    @Test
    fun `a cost stored without a complete breakdown publishes no breakdown totals`() {
        val shipmentToken = Token.generate<SHIPMENT>()

        write(shipmentToken)

        assertThat(costEvents().single().breakdownTotals).isNull()
    }

    @Test
    fun `re-ingesting the same charge does not publish duplicate events`() {
        val shipmentToken = Token.generate<SHIPMENT>()

        write(shipmentToken)
        write(shipmentToken)

        assertThat(costEvents()).hasSize(1)
    }

    @Test
    fun `a later charge for a shipment that already has a cost does not publish a second event`() {
        val shipmentToken = Token.generate<SHIPMENT>()

        write(shipmentToken)
        write(
            shipmentToken = shipmentToken,
            carrierInvoiceId = LATER_CARRIER_INVOICE_ID,
            netChargeAmountMinor = LATER_NET_CHARGE_AMOUNT_MINOR,
        )

        val events = costEvents()
        assertThat(events).hasSize(1)
        with(events.single()) {
            assertThat(carrierInvoiceId).isEqualTo(CARRIER_INVOICE_ID)
            assertThat(netChargeAmountMinor).isEqualTo(NET_CHARGE_AMOUNT_MINOR)
        }
    }

    @Test
    fun `each shipment's cost publishes its own event`() {
        val first = Token.generate<SHIPMENT>()
        val second = Token.generate<SHIPMENT>()

        write(first)
        write(second, trackingCode = OTHER_TRACKING_CODE)

        assertThat(costEvents().map { it.shipmentToken }).containsExactly(first, second)
    }

    private fun costEvents(): List<DtfInvoiceTrackingCodeCostEvent> = eventBus.takeEvents()

    private fun write(
        shipmentToken: Token<SHIPMENT>,
        trackingCode: String = TRACKING_CODE,
        carrierInvoiceId: String = CARRIER_INVOICE_ID,
        netChargeAmountMinor: Long = NET_CHARGE_AMOUNT_MINOR,
        breakdown: DtfInvoiceChargeBreakdown = DtfInvoiceChargeBreakdown.NotComputed,
    ) {
        writer.write(
            objectKey = OBJECT_KEY,
            charges = listOf(
                DtfCarrierInvoiceCharge(
                    feed = FEDEX_US_CA,
                    carrierInvoiceId = carrierInvoiceId,
                    invoiceDate = INVOICE_DATE,
                    trackingCode = trackingCode,
                    accountNumber = ACCOUNT_NUMBER,
                    netChargeAmountMinor = netChargeAmountMinor,
                    invoiceCurrency = CurrencyUnit.USD,
                    breakdown = breakdown,
                ),
            ),
            shipmentResolutionsByTrackingCode = mapOf(
                trackingCode to DtfInvoiceShipmentResolution.Resolved(shipmentToken),
            ),
            storeChargeBreakdowns = true,
        )
    }

    private fun storedToken(shipmentToken: Token<SHIPMENT>): Token<DTF_INVOICE_TRACKING_CODE_COST> =
        transactor.callPrimary { session ->
            DtfInvoiceTrackingCodeCostQueries.findByShipmentTokens(session, listOf(shipmentToken))
                .getValue(shipmentToken)
                .token
        }
}
