package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_PROMO
import com.faire.common.toCurrencyUnit
import com.faire.core.money.moneyOf
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductBasedCollectionPromo
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@LoggedEntity
@Entity
@Table(name = "product_based_collection_promo")
@IdClass(DbProductBasedCollectionPromo.PrimaryKey::class)
internal class DbProductBasedCollectionPromo internal constructor() : DbExposedEntity<PRODUCT_BASED_COLLECTION_PROMO> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbProductBasedCollectionPromo> {
        @Column(name = "token")
        private lateinit var token: Token<PRODUCT_BASED_COLLECTION_PROMO>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT_BASED_COLLECTION_PROMO>
        protected set

    @Transient
    override val id: Id<DbProductBasedCollectionPromo> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "display_product_token", updatable = false, insertable = false)
    lateinit var displayProduct: DbProduct

    @Column(name = "display_product_token", updatable = false)
    lateinit var displayProductToken: Token<PRODUCT>

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var type: ProductBasedCollectionPromo.Type
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var qualificationType: ProductBasedCollectionPromo.QualificationType
        protected set

    @RecomputeCartItemIssuesOnUpdate
    @Column
    private var minOrderAmountCents: Long? = null

    @RecomputeCartItemIssuesOnUpdate
    @Column
    private var minOrderAmountCurrency: CurrencyUnit? = null

    private fun setMinOrderAmount(minOrderAmount: FaireMoney?) {
        if (minOrderAmount != null) {
            val amountCents = minOrderAmount.amountCents ?: throw IllegalStateException("Missing amountCents!")
            val currencyUnit = minOrderAmount.currency?.toCurrencyUnit()
                ?: throw IllegalStateException("Missing or invalid currency unit: ${minOrderAmount.currency}")

            minOrderAmountCents = amountCents
            minOrderAmountCurrency = currencyUnit
        } else {
            minOrderAmountCents = null
            minOrderAmountCurrency = null
        }
    }

    val minOrderAmount: FaireMoney?
        get() {
            return if (minOrderAmountCents != null && minOrderAmountCurrency != null) {
                moneyOf(minOrderAmountCents!!, minOrderAmountCurrency!!)
            } else {
                null
            }
        }

    @Column
    var minOrderQuantity: Long? = null
        protected set

    @RecomputeCartItemIssuesOnUpdate
    @Column
    var isActive: Boolean = false
        protected set

    @Column(name = "product_based_collection_token", updatable = false)
    lateinit var productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>

    fun sync(
        session: WriteSession,
        productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
        eventItem: ProductBasedCollectionEvent.Promo,
    ) {
        this.token = eventItem.token
        this.displayProductToken = eventItem.displayProductToken
        this.type = eventItem.type
        this.qualificationType = eventItem.qualificationType
        this.setMinOrderAmount(eventItem.minOrderAmount)
        this.minOrderQuantity = eventItem.minOrderQuantity
        this.isActive = eventItem.isActive
        this.productBasedCollectionToken = productBasedCollectionToken
        session.save(this)
    }
}
