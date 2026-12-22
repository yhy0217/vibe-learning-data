package com.faire.shipping.dtf_invoices.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.DTF_INVOICE_TRACKING_CODE_COST
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.shipments.DtfInvoiceCostBreakdownTotals
import com.faire.shipments.DtfInvoiceTrackingCodeCostEvent
import com.faire.shipments.ShipmentCarrier
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.DynamicUpdate
import org.joda.money.CurrencyUnit
import org.joda.time.LocalDate
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity(name = "dtf_invoice_tracking_code_costs")
@Table(name = "dtf_invoice_tracking_code_costs")
@DynamicUpdate
@TagProductArea(ProductArea.DUTIES)
class DbDtfInvoiceTrackingCodeCost :
    DbTimestampedEntity,
    DbExposedEntity<DTF_INVOICE_TRACKING_CODE_COST>,
    PublishableEntity<DtfInvoiceTrackingCodeCostEvent> {
    private constructor(
        invoiceFeed: String,
        carrier: ShipmentCarrier,
        carrierInvoiceId: String,
        invoiceDate: LocalDate,
        trackingCode: String,
        accountNumber: String,
        netChargeAmountMinor: Long,
        invoiceCurrency: CurrencyUnit,
        shipmentToken: Token<SHIPMENT>,
        breakdownTotals: DtfInvoiceCostBreakdownTotals?,
    ) : super() {
        this.token = Token.generate()
        this.invoiceFeed = invoiceFeed
        this.carrier = carrier
        this.carrierInvoiceId = carrierInvoiceId
        this.invoiceDate = invoiceDate
        this.trackingCode = trackingCode
        this.accountNumber = accountNumber
        this.netChargeAmountMinor = netChargeAmountMinor
        this.dutiesAmountMinor = breakdownTotals?.dutiesAmountMinor
        this.taxesAmountMinor = breakdownTotals?.taxesAmountMinor
        this.feesAmountMinor = breakdownTotals?.feesAmountMinor
        this.disbursementFeesAmountMinor = breakdownTotals?.disbursementFeesAmountMinor
        this.invoiceCurrency = invoiceCurrency
        this.shipmentToken = shipmentToken
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<DTF_INVOICE_TRACKING_CODE_COST>
        protected set

    @get:Transient
    override val id: Id<DbDtfInvoiceTrackingCodeCost>
        get() = Id.of(0)

    @Column
    @Version
    override var version: Long = 0

    @Column(nullable = false)
    lateinit var invoiceFeed: String
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    lateinit var carrier: ShipmentCarrier
        protected set

    @Column(nullable = false)
    lateinit var carrierInvoiceId: String
        protected set

    @Column(nullable = false)
    lateinit var invoiceDate: LocalDate
        protected set

    @Column(nullable = false)
    lateinit var trackingCode: String
        protected set

    @Column(nullable = false)
    lateinit var accountNumber: String
        protected set

    @Column(nullable = false)
    var netChargeAmountMinor: Long = 0
        protected set

    @Column
    var dutiesAmountMinor: Long? = null
        protected set

    @Column
    var taxesAmountMinor: Long? = null
        protected set

    @Column
    var feesAmountMinor: Long? = null
        protected set

    @Column
    var disbursementFeesAmountMinor: Long? = null
        protected set

    val breakdownTotals: DtfInvoiceCostBreakdownTotals?
        get() {
            val duties = dutiesAmountMinor ?: return null
            val taxes = taxesAmountMinor ?: return null
            val fees = feesAmountMinor ?: return null
            val disbursementFees = disbursementFeesAmountMinor ?: return null
            return DtfInvoiceCostBreakdownTotals(
                dutiesAmountMinor = duties,
                taxesAmountMinor = taxes,
                feesAmountMinor = fees,
                disbursementFeesAmountMinor = disbursementFees,
            )
        }

    @Column(nullable = false)
    lateinit var invoiceCurrency: CurrencyUnit
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var shipmentToken: Token<SHIPMENT>
        protected set

    override fun getEvent(wireAdapter: WireAdapter): DtfInvoiceTrackingCodeCostEvent {
        return DtfInvoiceTrackingCodeCostEvent(
            token = token,
            version = version,
            invoiceFeed = invoiceFeed,
            carrier = carrier,
            carrierInvoiceId = carrierInvoiceId,
            invoiceDate = invoiceDate.toString(),
            trackingCode = trackingCode,
            accountNumber = accountNumber,
            netChargeAmountMinor = netChargeAmountMinor,
            invoiceCurrency = invoiceCurrency,
            shipmentToken = shipmentToken,
            breakdownTotals = breakdownTotals,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            invoiceFeed: String,
            carrier: ShipmentCarrier,
            carrierInvoiceId: String,
            invoiceDate: LocalDate,
            trackingCode: String,
            accountNumber: String,
            netChargeAmountMinor: Long,
            invoiceCurrency: CurrencyUnit,
            shipmentToken: Token<SHIPMENT>,
            breakdownTotals: DtfInvoiceCostBreakdownTotals?,
        ): DbDtfInvoiceTrackingCodeCost {
            return session.save(
                DbDtfInvoiceTrackingCodeCost(
                    invoiceFeed = invoiceFeed,
                    carrier = carrier,
                    carrierInvoiceId = carrierInvoiceId,
                    invoiceDate = invoiceDate,
                    trackingCode = trackingCode,
                    accountNumber = accountNumber,
                    netChargeAmountMinor = netChargeAmountMinor,
                    invoiceCurrency = invoiceCurrency,
                    shipmentToken = shipmentToken,
                    breakdownTotals = breakdownTotals,
                ),
            )
        }
    }
}
