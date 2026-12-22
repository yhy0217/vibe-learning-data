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

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
@Suppress("EntityClassMustHaveVersionOrBeImmutable")
@YawnEntity
@Entity
@Table(name = "faire_discounts")
internal class DbFaireDiscount() : DbExposedEntity<BRAND_DISCOUNT>, DbTimestampedEntity() {

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbFaireDiscount>

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<BRAND_DISCOUNT>

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var type: InternalBrandDiscount.DiscountType

    @Column(nullable = true)
    var code: String? = null

    @Column(nullable = true)
    private var flat_amount_cents: Long? = null

    @Column(nullable = true)
    var percentage: Double? = null

    @Column(nullable = false)
    var includes_free_shipping: Boolean = false

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn
    lateinit var brand_order: DbFaireBrandOrder

    @Column(nullable = false)
    var deleted: Boolean = false

    var flatAmount: FaireMoney?
        get() = flat_amount_cents?.let { moneyOf(it, brand_order.currency) }
        set(value) {
            flat_amount_cents = if (value != null) {
                check(value.currency == brand_order.currency.name)
                value.amountCents
            } else {
                null
            }
        }

    constructor(
        discount: InternalBrandDiscount,
        dbBrandOrder: DbFaireBrandOrder,
    ) : this() {
        discount.type
        this.token = discount.token?.toToken()!!
        this.type = discount.type!!
        this.code = discount.code
        this.flat_amount_cents = discount.amount?.amountCents
        this.percentage = discount.bps?.div(100.0)
        this.includes_free_shipping = discount.includesFreeShipping!!
        this.brand_order = dbBrandOrder
    }
}
