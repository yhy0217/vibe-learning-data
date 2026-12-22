package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SPECIFIC_CREDIT
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.money.moneyOf
import com.faire.orders.events.BrandSpecificCreditEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandSpecificCredit
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Payment
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@IdClass(DbBrandSpecificCredit.PrimaryKey::class)
@Table(name = "brand_specific_credits")
internal class DbBrandSpecificCredit :
    DbTimestampedEntity(),
    DbExposedEntity<BRAND_SPECIFIC_CREDIT>,
    DbReplicatedEntity<BrandSpecificCreditEvent> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbBrandSpecificCredit> {
        @Column(name = "token")
        private lateinit var token: Token<BRAND_SPECIFIC_CREDIT>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<BRAND_SPECIFIC_CREDIT>
        protected set

    @Transient
    override val id: Id<DbBrandSpecificCredit> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column
    var exclusivityAgreementToken: Token<EXCLUSIVITY_AGREEMENT>? = null
        protected set

    @Column
    var parentCreditToken: Token<BRAND_SPECIFIC_CREDIT>? = null
        protected set

    @Column
    var retailerToken: Token<RETAILER>? = null
        protected set

    @Column
    var brandToken: Token<BRAND>? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var type: BrandSpecificCredit.BrandSpecificCreditType? = null
        protected set

    @Column
    var amountMinor: Long = 0
        protected set

    @Column
    lateinit var retailerCurrency: CurrencyUnit
        protected set

    @Column
    lateinit var expiresAt: DateTime
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var payoutState: BrandSpecificCredit.PayoutState
        protected set

    @Column
    var outgoingPaymentAmountMinor: Long? = null
        protected set

    @Column
    var outgoingPaymentCurrency: CurrencyUnit? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var outgoingPaymentState: Payment.State? = null
        protected set

    @Column
    var outgoingPaymentCreatedAt: DateTime? = null
        protected set

    val amount: FaireMoney
        get() = moneyOf(amountMinor, retailerCurrency)

    val outgoingPaymentAmount: FaireMoney?
        get() {
            val amount = outgoingPaymentAmountMinor ?: return null
            val currency = outgoingPaymentCurrency ?: return null
            return moneyOf(amount, currency)
        }

    override fun sync(event: BrandSpecificCreditEvent) {
        sourceVersion = event.version
        token = event.token
        exclusivityAgreementToken = event.exclusivityAgreementToken
        parentCreditToken = event.parentCreditToken
        retailerToken = event.retailerToken
        brandToken = event.brandToken
        type = event.type
        amountMinor = event.amount.amountCents!!
        retailerCurrency = CurrencyUnit.of(event.amount.currency!!)
        expiresAt = event.expiresAt
        payoutState = event.payoutState
        outgoingPaymentAmountMinor = event.outgoingPaymentAmount?.amountCents
        outgoingPaymentCurrency = event.outgoingPaymentAmount?.currency?.let { CurrencyUnit.of(it) }
        outgoingPaymentState = event.outgoingPaymentState
        outgoingPaymentCreatedAt = event.outgoingPaymentCreatedAt
        createdAt = event.createdAt
    }

    override fun initialize(session: WriteSession, event: BrandSpecificCreditEvent) = Unit
}
