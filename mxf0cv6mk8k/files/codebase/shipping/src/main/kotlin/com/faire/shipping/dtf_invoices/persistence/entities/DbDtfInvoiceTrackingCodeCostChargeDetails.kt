package com.faire.shipping.dtf_invoices.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.DTF_INVOICE_TRACKING_CODE_COST
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity(name = "dtf_invoice_tracking_code_cost_charge_details")
@Table(name = "dtf_invoice_tracking_code_cost_charge_details")
@TagProductArea(ProductArea.DUTIES)
class DbDtfInvoiceTrackingCodeCostChargeDetails : DbTimestampedEntity {
    private constructor(
        costToken: Token<DTF_INVOICE_TRACKING_CODE_COST>,
        chargeDetails: DtfInvoiceCostChargeDetails,
    ) : super() {
        this.dtfInvoiceTrackingCodeCostToken = costToken
        this.chargeDetails = chargeDetails
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var dtfInvoiceTrackingCodeCostToken: Token<DTF_INVOICE_TRACKING_CODE_COST>
        protected set

    @get:Transient
    override val id: Id<DbDtfInvoiceTrackingCodeCostChargeDetails>
        get() = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(updatable = false, nullable = false)
    @SerializeAsJson
    lateinit var chargeDetails: DtfInvoiceCostChargeDetails
        protected set

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            costToken: Token<DTF_INVOICE_TRACKING_CODE_COST>,
            chargeDetails: DtfInvoiceCostChargeDetails,
        ): DbDtfInvoiceTrackingCodeCostChargeDetails {
            return session.save(
                DbDtfInvoiceTrackingCodeCostChargeDetails(
                    costToken = costToken,
                    chargeDetails = chargeDetails,
                ),
            )
        }
    }
}

data class DtfInvoiceCostChargeDetails(
    val fees: List<DtfInvoiceCostFee> = listOf(),
    val duties: List<DtfInvoiceCostDuty> = listOf(),
    val taxes: List<DtfInvoiceCostTax> = listOf(),
)

data class DtfInvoiceCostFee(
    val code: String?,
    val name: String,
    val amountMinor: Long,
)

data class DtfInvoiceCostDuty(
    val code: String?,
    val name: String,
    val amountMinor: Long,
)

data class DtfInvoiceCostTax(
    val code: String?,
    val name: String,
    val amountMinor: Long,
)
