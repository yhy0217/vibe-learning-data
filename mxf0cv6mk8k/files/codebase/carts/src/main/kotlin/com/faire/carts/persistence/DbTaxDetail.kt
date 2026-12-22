package com.faire.carts.persistence

import com.faire.carts.TaxDetailEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.TAX_DETAIL
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.money.moneyOf
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.TaxDetail
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Replicated from backend, not owned by carts service.
 */
@YawnEntity
@Entity
@Table(name = "tax_details")
@IdClass(DbTaxDetail.PrimaryKey::class)
internal class DbTaxDetail internal constructor() : DbExposedEntity<TAX_DETAIL>, Wireable<TaxDetail> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbTaxDetail> {
        // The actual PK in cockroach is (cart_token, token).
        @Column(name = "token")
        private lateinit var token: Token<TAX_DETAIL>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<TAX_DETAIL>

    @Column(name = "cart_token")
    lateinit var cartToken: Token<CART>

    @Transient
    override val id: Id<DbTaxDetail> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    var sourceVersion: Long = 0
        protected set

    @Column
    var taxType: String? = null
        protected set

    @Column
    var name: String? = null
        protected set

    @Column
    var taxableValueCents: Long = 0
        protected set

    @Column
    var description: String? = null
        protected set

    @Column
    var amountCents: Long = 0
        protected set

    // Cart item tax details are stored in the currency of the cart item (the currency of the price backing the item)
    @Column(nullable = false)
    lateinit var currency: CurrencyUnit
        protected set

    // Brand token for grouping tax details by brand
    @Column(name = "brand_token")
    var brandToken: Token<BRAND>? = null
        protected set

    val amount: FaireMoney
        get() = moneyOf(amountCents, currency)

    val taxableValue: FaireMoney
        get() = moneyOf(taxableValueCents, currency)

    override fun toWire(wireAdapter: WireAdapter): TaxDetail {
        return TaxDetail(
            taxType = taxType,
            name = name,
            description = description,
            amountCents = amountCents,
            amount = amount,
            taxableValue = taxableValue,
        )
    }

    fun sync(event: TaxDetailEvent) {
        token = event.token
        cartToken = event.cartToken
        sourceVersion = event.sourceVersion
        taxType = event.taxType
        name = event.name
        taxableValueCents = event.taxableValueCents
        description = event.description
        amountCents = event.amountCents
        currency = event.currency
        brandToken = event.brandToken
    }

    internal object Factory {
        fun syncOrCreate(session: WriteSession, events: List<TaxDetailEvent>): MutableSet<DbTaxDetail> {
            val existingEntities = session.createYawnCriteria(DbTaxDetailTable) { taxDetails ->
                addIn(taxDetails.token, events.map { it.token })
            }.list()
                .associateBy { dbTaxDetail -> dbTaxDetail.token }

            return events.map { event ->
                val dbTaxDetail = existingEntities[event.token] ?: DbTaxDetail()
                dbTaxDetail.sync(event)
                session.save(dbTaxDetail)
                dbTaxDetail
            }.toMutableSet()
        }
    }

    constructor(
        token: Token<TAX_DETAIL>,
        cartToken: Token<CART>,
        sourceVersion: Long,
        taxType: String?,
        name: String?,
        taxableValue: FaireMoney,
        description: String?,
        taxAmount: FaireMoney,
        brandToken: Token<BRAND>?,
    ) : this() {
        require(taxableValue.currency == taxAmount.currency) { "Tax detail currencies must match" }

        this.token = token
        this.cartToken = cartToken
        this.sourceVersion = sourceVersion
        this.taxType = taxType
        this.name = name
        this.taxableValueCents = taxableValue.amountCents!!
        this.description = description
        this.amountCents = taxAmount.amountCents!!
        this.currency = CurrencyUnit.of(taxAmount.currency)
        this.brandToken = brandToken
    }
}
