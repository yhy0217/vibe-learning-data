package com.faire.shipping.dtf_invoices.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.session.TestWriteModeAdjudicatorModule
import com.faire.shipments.DtfInvoiceCostBreakdownTotals
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.joda.money.CurrencyUnit
import org.joda.time.LocalDate
import org.junit.Rule
import org.junit.Test
import javax.persistence.PersistenceException

private const val INVOICE_FEED = "FEDEX_US_CA"
private const val CARRIER_INVOICE_ID = "260276142"
private const val TRACKING_CODE = "794657894653"
private const val OTHER_TRACKING_CODE = "794657894654"
private const val ACCOUNT_NUMBER = "123456789"
private const val NET_CHARGE_AMOUNT_MINOR = 1685L
private val INVOICE_DATE = LocalDate(2026, 9, 3)
private val BREAKDOWN_TOTALS = DtfInvoiceCostBreakdownTotals(
    dutiesAmountMinor = 1000L,
    taxesAmountMinor = 485L,
    feesAmountMinor = 200L,
    disbursementFeesAmountMinor = 150L,
)

@TagProductArea(ProductArea.DUTIES)
@DisableInjectorCache
internal class DbDtfInvoiceTrackingCodeCostTest {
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
    private lateinit var factory: DbDtfInvoiceTrackingCodeCost.Factory

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Test
    fun `a cost round-trips every persisted field`() {
        val shipmentToken = Token.generate<SHIPMENT>()

        val token = transactor.callPrimary { create(it, shipmentToken, breakdownTotals = BREAKDOWN_TOTALS).token }

        val saved = transactor.callPrimaryReadOnly { fetch(it, shipmentToken) }
        assertThat(saved.token).isEqualTo(token)
        assertThat(saved.invoiceFeed).isEqualTo(INVOICE_FEED)
        assertThat(saved.carrier).isEqualTo(ShipmentCarrier.FEDEX)
        assertThat(saved.carrierInvoiceId).isEqualTo(CARRIER_INVOICE_ID)
        assertThat(saved.invoiceDate).isEqualTo(INVOICE_DATE)
        assertThat(saved.trackingCode).isEqualTo(TRACKING_CODE)
        assertThat(saved.accountNumber).isEqualTo(ACCOUNT_NUMBER)
        assertThat(saved.netChargeAmountMinor).isEqualTo(NET_CHARGE_AMOUNT_MINOR)
        assertThat(saved.invoiceCurrency).isEqualTo(CurrencyUnit.USD)
        assertThat(saved.shipmentToken).isEqualTo(shipmentToken)
        assertThat(saved.version).isEqualTo(0L)
        assertThat(saved.breakdownTotals).isEqualTo(BREAKDOWN_TOTALS)
    }

    @Test
    fun `a second cost for the same shipment violates the unique index`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        transactor.callPrimary { create(it, shipmentToken) }

        assertThatThrownBy {
            transactor.callPrimary { create(it, shipmentToken, carrierInvoiceId = "260400001") }
        }.isInstanceOf(PersistenceException::class.java)
            .hasCauseInstanceOf(ConstraintViolationException::class.java)

        val stored = transactor.callPrimaryReadOnly { findAll(it, shipmentToken) }
        assertThat(stored.map { it.carrierInvoiceId }).containsExactly(CARRIER_INVOICE_ID)
    }

    @Test
    fun `costs for different shipments coexist`() {
        val first = Token.generate<SHIPMENT>()
        val second = Token.generate<SHIPMENT>()

        transactor.callPrimary { create(it, first) }
        transactor.callPrimary { create(it, second, trackingCode = OTHER_TRACKING_CODE) }

        assertThat(transactor.callPrimaryReadOnly { fetch(it, first).trackingCode }).isEqualTo(TRACKING_CODE)
        assertThat(transactor.callPrimaryReadOnly { fetch(it, second).trackingCode }).isEqualTo(OTHER_TRACKING_CODE)
    }

    private fun create(
        session: WriteSession,
        shipmentToken: Token<SHIPMENT>,
        carrierInvoiceId: String = CARRIER_INVOICE_ID,
        trackingCode: String = TRACKING_CODE,
        breakdownTotals: DtfInvoiceCostBreakdownTotals? = null,
    ): DbDtfInvoiceTrackingCodeCost = factory.create(
        session = session,
        invoiceFeed = INVOICE_FEED,
        carrier = ShipmentCarrier.FEDEX,
        carrierInvoiceId = carrierInvoiceId,
        invoiceDate = INVOICE_DATE,
        trackingCode = trackingCode,
        accountNumber = ACCOUNT_NUMBER,
        netChargeAmountMinor = NET_CHARGE_AMOUNT_MINOR,
        invoiceCurrency = CurrencyUnit.USD,
        shipmentToken = shipmentToken,
        breakdownTotals = breakdownTotals,
    )

    private fun fetch(session: ReadSession, shipmentToken: Token<SHIPMENT>): DbDtfInvoiceTrackingCodeCost =
        findAll(session, shipmentToken).single()

    private fun findAll(
        session: ReadSession,
        shipmentToken: Token<SHIPMENT>,
    ): List<DbDtfInvoiceTrackingCodeCost> = session.createYawnCriteria(DbDtfInvoiceTrackingCodeCostTable) {
        addEq(it.shipmentToken, shipmentToken)
    }.list()
}
