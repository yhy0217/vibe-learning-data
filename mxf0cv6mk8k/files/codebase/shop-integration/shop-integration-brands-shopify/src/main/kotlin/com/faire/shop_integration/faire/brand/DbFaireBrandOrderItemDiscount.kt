package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_DISCOUNT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.proto.data.FaireMoney
import com.faire.retailers.internal_service.InternalBrandDiscount
import com.faire.retailers.internal_service.InternalBrandDiscount.DiscountType
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
@YawnEntity
@Entity
@Table(name = "faire_brand_order_item_discounts")
internal class DbFaireBrandOrderItemDiscount() : DbExposedEntity<BRAND_DISCOUNT>, DbTimestampedEntity() {

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbFaireBrandOrderItemDiscount>

    @Column(nullable = false)
    @Version
    var version: Long = 0
        protected set

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<BRAND_DISCOUNT>

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var type: DiscountType

    @Column(nullable = true)
    private var flatAmountCents: Long? = null

    @Column(nullable = true)
    var percentage: Double? = null

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn
    lateinit var orderItem: DbFaireBrandOrderItem

    @Column(nullable = false)
    var deleted: Boolean = false

    var flatAmount: FaireMoney?
        get() = flatAmountCents?.let { moneyOf(it, orderItem.brand_order.currency) }
        set(value) {
            flatAmountCents = if (value != null) {
                check(value.currency == orderItem.brand_order.currency.name)
                value.amountCents
            } else {
                null
            }
        }

    constructor(
        discount: InternalBrandDiscount,
        dbOrderItem: DbFaireBrandOrderItem,
    ) : this() {
        this.orderItem = dbOrderItem
        this.token = discount.token!!.toToken()
        this.type = discount.type!!
        this.flatAmount = discount.amount?.amountCents?.let { moneyOf(it, orderItem.brand_order.currency) }
        this.percentage = discount.bps?.div(100.0)
    }
}
