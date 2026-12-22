package com.faire.layout.persistence

import com.faire.carts.CartItemEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import javax.persistence.Column
import javax.persistence.ConstraintMode
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.ForeignKey
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "cart_items")
@TagProductArea(ProductArea.CART)
internal class DbCartItem :
    DbTimestampedEntity(),
    DbReplicatedEntity<CartItemEvent>,
    DbExposedEntity<CART_ITEM> {
    @Transient
    override val id: Id<DbCartItem> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<CART_ITEM>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(name = "cart_token", nullable = false)
    lateinit var cartToken: Token<CART>
        protected set

    @Column(name = "brand_token", nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(name = "retailer_token")
    var retailerToken: Token<RETAILER>? = null
        protected set

    @Column(name = "product_token", nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
        foreignKey = ForeignKey(ConstraintMode.NO_CONSTRAINT),
    )
    var product: DbProduct? = null
        protected set

    @Column(name = "product_option_token", nullable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @Column(name = "product_collection_token")
    var productCollectionToken: Token<PREPACK>? = null
        protected set

    @Column(name = "quantity")
    var quantity: Long? = null
        protected set

    @Column(name = "price_cents")
    var priceCents: Long? = null
        protected set

    @Column(name = "currency")
    var currency: CurrencyUnit? = null
        protected set

    @Column(name = "tester_price_cents")
    var testerPriceCents: Long? = null
        protected set

    @Column(name = "tester_price_currency")
    var testerPriceCurrency: CurrencyUnit? = null
        protected set

    @Column(name = "includes_tester")
    var includesTester: Boolean? = null
        protected set

    @Column(name = "saved_for_later")
    var savedForLater: Boolean? = null
        protected set

    override fun initialize(session: WriteSession, event: CartItemEvent) {
        token = event.token
    }

    override fun sync(event: CartItemEvent) {
        sourceVersion = event.version
        cartToken = event.cartToken
        brandToken = event.brandToken
        retailerToken = event.retailerToken
        productToken = event.productToken
        productOptionToken = event.productOptionToken
        productCollectionToken = event.productCollectionToken
        quantity = event.quantity
        priceCents = event.price.amountCents
        currency = event.price.currencyUnit()
        testerPriceCents = event.testerPrice.amountCents
        testerPriceCurrency = event.testerPrice.currencyUnit()
        includesTester = event.includesTester
        savedForLater = event.savedForLater
        val createdAt = event.createdAt
        if (createdAt != null) {
            this.createdAt = createdAt
        }
        val updatedAt = event.updatedAt
        if (updatedAt != null) {
            this.updatedAt = updatedAt
        }
    }
}
