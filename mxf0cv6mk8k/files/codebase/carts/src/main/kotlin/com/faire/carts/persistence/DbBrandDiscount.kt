package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_DISCOUNT
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.BRAND_SPECIFIC_CREDIT
import com.faire.common.TokenType.ORDER_ITEM
import com.faire.common.TokenType.RETAILER
import com.faire.orders.events.brand_orders.BrandDiscountEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandDiscount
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
import javax.persistence.JoinColumns
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * A row of already-consumed brand discount, replicated from the monolith's `brand_discounts`
 * table as a child of [DbBrandOrder]. Only [REPLICATED_TYPES] are replicated: those are the
 * discount types the carts brand-discount generators need in order to compute how much of an
 * original grant has already been used. Rows of any other type are never persisted here.
 */
@YawnEntity
@Entity
@IdClass(DbBrandDiscount.PrimaryKey::class)
@Table(name = "brand_discounts")
internal class DbBrandDiscount :
    DbTimestampedEntity(),
    DbExposedEntity<BRAND_DISCOUNT> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbBrandDiscount> {
        @Column(name = "token")
        private lateinit var token: Token<BRAND_DISCOUNT>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<BRAND_DISCOUNT>
        protected set

    @Transient
    override val id: Id<DbBrandDiscount> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    var sourceVersion: Long = 0
        protected set

    @Column(name = "retailer_token", updatable = false)
    lateinit var retailerToken: Token<RETAILER>
        protected set

    @Column(name = "brand_order_token", updatable = false)
    lateinit var brandOrderToken: Token<BRAND_ORDER>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumns(
        JoinColumn(name = "retailer_token", referencedColumnName = "retailer_token", insertable = false, updatable = false),
        JoinColumn(name = "brand_order_token", referencedColumnName = "token", insertable = false, updatable = false),
    )
    lateinit var brandOrder: DbBrandOrder
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var type: BrandDiscount.Type
        protected set

    @Column
    var amountBps: Long = 0
        protected set

    @Column
    var retailerAmountMinor: Long = 0
        protected set

    @Column
    lateinit var retailerCurrency: CurrencyUnit
        protected set

    @Column
    var appliedBrandSpecificCreditToken: Token<BRAND_SPECIFIC_CREDIT>? = null
        protected set

    /**
     * Null for an order-level discount; set when the discount was applied to a specific order
     * item rather than the order as a whole. Not currently filtered on by [BrandDiscountQueries]
     * (matching the monolith reads those queries mirror, which don't filter on it either), but
     * kept so a caller that does need to distinguish item-level rows can.
     */
    @Column
    var orderItemToken: Token<ORDER_ITEM>? = null
        protected set

    fun sync(dbBrandOrder: DbBrandOrder, event: BrandDiscountEvent, type: BrandDiscount.Type) {
        token = event.token
        sourceVersion = event.version
        retailerToken = dbBrandOrder.cid.retailerToken
        brandOrderToken = dbBrandOrder.cid.token
        brandOrder = dbBrandOrder
        this.type = type
        amountBps = event.amountBps ?: 0L
        retailerAmountMinor = event.retailerAmountMinor
        retailerCurrency = CurrencyUnit.of(event.retailerCurrency)
        appliedBrandSpecificCreditToken = event.appliedBrandSpecificCreditToken
        orderItemToken = event.orderItemToken
    }

    internal object Factory {
        fun create(
            session: WriteSession,
            dbBrandOrder: DbBrandOrder,
            event: BrandDiscountEvent,
            type: BrandDiscount.Type,
        ): DbBrandDiscount {
            val discount = DbBrandDiscount().apply { sync(dbBrandOrder, event, type) }
            session.save(discount)
            return discount
        }
    }

    companion object {
        val REPLICATED_TYPES: Set<BrandDiscount.Type> = setOf(
            BrandDiscount.Type.ELEVATE_SIGNUP,
            BrandDiscount.Type.BRAND_SPECIFIC_CREDIT,
            BrandDiscount.Type.R2M_REFERRAL,
        )
    }
}
