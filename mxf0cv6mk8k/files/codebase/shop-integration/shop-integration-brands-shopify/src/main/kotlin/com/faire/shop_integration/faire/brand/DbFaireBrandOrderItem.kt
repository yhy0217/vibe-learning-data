package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.ORDER_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.proto.data.FaireMoney
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.yawn.YawnEntity
import java.time.Instant
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
@Suppress("EntityClassMustHaveVersionOrBeImmutable")
@Entity
@Table(name = "faire_brand_order_items")
@YawnEntity
internal class DbFaireBrandOrderItem() : DbEntity, DbTimestampedEntity() {

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbFaireBrandOrderItem>

    @Column(nullable = false)
    lateinit var token: Token<ORDER_ITEM>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false)
    lateinit var brand_order: DbFaireBrandOrder
        protected set

    @Column(nullable = false)
    lateinit var product_token: Token<PRODUCT>

    @Column(nullable = false)
    lateinit var product_option_token: Token<PRODUCT_OPTION>

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_option_token",
        referencedColumnName = "token",
        nullable = false,
        insertable = false,
        updatable = false,
    )
    lateinit var brand_product_option: DbFaireBrandProductOption

    @Column(name = "brand_product_option_id", insertable = true, updatable = false)
    var brandProductOptionId: Id<DbFaireBrandProductOption>? = null
        protected set

    @Column(nullable = false)
    lateinit var product_name: String

    @Column(nullable = false)
    lateinit var product_option_name: String

    @Column(nullable = false)
    var quantity: Long = 0

    @Column
    var sku: String? = null

    @Column(nullable = false)
    private var price_cents: Long = 0

    @Column(nullable = false)
    var includes_tester: Boolean = false

    @Column
    private var tester_price_cents: Long? = null

    @Column(nullable = false)
    lateinit var faire_created_at: Instant
        protected set

    @Column(nullable = false)
    lateinit var faire_updated_at: Instant

    @Column(nullable = false)
    var deleted: Boolean = false

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "order_item")
    private var customizations: MutableList<DbFaireBrandOrderItemCustomization> = mutableListOf()

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "faireBrandOrderItem")
    private var taxes: MutableList<DbFaireTaxItem> = mutableListOf()

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "orderItem")
    private var discounts: MutableSet<DbFaireBrandOrderItemDiscount>? = null

    /** The latest version in the owning service of this entity. */
    @Column
    var sourceVersion: Long = 0

    fun getTaxes(includeDeleted: Boolean): List<DbFaireTaxItem> {
        if (includeDeleted) return taxes.toList()

        return taxes.filter { !it.deleted }.toList()
    }

    fun addTax(newTax: DbFaireTaxItem) {
        taxes.add(newTax)
    }

    var price: FaireMoney
        get() = moneyOf(price_cents, brand_order.currency)
        set(value) {
            check(value.currency == brand_order.currency.name)
            price_cents = value.amountCents!!
        }

    var testerPrice: FaireMoney?
        get() = tester_price_cents?.let { moneyOf(it, brand_order.currency) }
        set(value) {
            if (includes_tester) {
                check(value!!.currency == brand_order.currency.name)
                tester_price_cents = value.amountCents
            }
        }

    fun getCustomizations(includeDeleted: Boolean): List<DbFaireBrandOrderItemCustomization> {
        if (includeDeleted) {
            return customizations.toList()
        }

        return customizations.filter { !it.deleted }.toList()
    }

    fun setCustomizations(newCustomizations: List<DbFaireBrandOrderItemCustomization>) {
        customizations = newCustomizations.toMutableList()
    }

    fun getDiscounts(includeDeleted: Boolean): Set<DbFaireBrandOrderItemDiscount> {
        val includedDiscounts = if (includeDeleted) {
            discounts?.toSet()
        } else {
            discounts?.filter { !it.deleted }?.toSet()
        }

        return includedDiscounts ?: setOf()
    }

    fun setDiscounts(newDiscounts: Set<DbFaireBrandOrderItemDiscount>) {
        discounts = newDiscounts.toMutableSet()
    }

    constructor(
        internalOrderItem: InternalOrderItem,
        dbFaireBrandOrder: DbFaireBrandOrder,
        dbBrandProductOption: DbFaireBrandProductOption,
    ) : this() {
        this.token = internalOrderItem.token!!.toToken()
        this.brand_order = dbFaireBrandOrder
        this.product_name = internalOrderItem.productName!!
        this.brand_product_option = dbBrandProductOption
        this.brandProductOptionId = dbBrandProductOption.id
        this.product_token = internalOrderItem.productToken!!.toToken()
        this.product_option_token = internalOrderItem.productOptionToken!!.toToken()
        this.product_option_name = internalOrderItem.productOptionName!!
        this.quantity = internalOrderItem.quantity!!
        this.sku = internalOrderItem.sku
        this.price_cents = internalOrderItem.brandPriceCents!!
        this.includes_tester = internalOrderItem.includesTester!!
        this.tester_price_cents = internalOrderItem.testerPriceCents
        this.faire_created_at = Instant.ofEpochMilli(internalOrderItem.createdAt!!)
        this.faire_updated_at = Instant.ofEpochMilli(internalOrderItem.updatedAt!!)
        this.deleted = false
    }
}
