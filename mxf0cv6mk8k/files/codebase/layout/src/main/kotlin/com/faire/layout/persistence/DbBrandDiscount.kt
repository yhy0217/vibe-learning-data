package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_DISCOUNT
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.BRAND_SPECIFIC_CREDIT
import com.faire.common.TokenType.ORDER_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.events.brand_orders.BrandDiscountEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandDiscount
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_discounts")
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class DbBrandDiscount :
    DbExposedEntity<BRAND_DISCOUNT>,
    SerializableForHibernateBugHHH7668 {

    @Transient
    override val id: Id<DbBrandDiscount> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<BRAND_DISCOUNT>

    @Column
    @Version
    var version: Long = 0

    @Column(name = "brand_order_token")
    lateinit var brandOrderToken: Token<BRAND_ORDER>

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_order_token", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var brandOrder: DbBrandOrder
        protected set

    @Column(name = "order_item_token")
    var orderItemToken: Token<ORDER_ITEM>? = null

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var type: BrandDiscount.Type

    @Column
    var amountBps: Long = 0

    @Column
    var retailerAmountMinor: Long = 0

    @Column
    lateinit var retailerCurrency: CurrencyUnit

    @Column(name = "applied_brand_specific_credit_token")
    var appliedBrandSpecificCreditToken: Token<BRAND_SPECIFIC_CREDIT>? = null

    @Column
    var isBrandFunded: Boolean? = null

    /**
     * [type] is resolved by the caller rather than parsed from [BrandDiscountEvent.type] here, so that a discount
     * carrying a [BrandDiscount.Type] this service does not know yet is skipped upstream instead of throwing.
     */
    fun sync(
        session: WriteSession,
        brandOrderToken: Token<BRAND_ORDER>,
        event: BrandDiscountEvent,
        type: BrandDiscount.Type,
    ) {
        this.token = event.token
        this.brandOrderToken = brandOrderToken
        this.orderItemToken = event.orderItemToken
        this.type = type
        this.amountBps = event.amountBps ?: 0L
        this.retailerAmountMinor = event.retailerAmountMinor
        this.retailerCurrency = CurrencyUnit.of(event.retailerCurrency)
        this.appliedBrandSpecificCreditToken = event.appliedBrandSpecificCreditToken
        this.isBrandFunded = event.isBrandFunded
        session.save(this)
    }
}
