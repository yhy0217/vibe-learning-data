package com.faire.unlisted_products.persistence

import com.faire.api.requireRequest
import com.faire.carts.proto.UnlistedProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.UNLISTED_PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.money.currencyUnit
import com.faire.core.money.moneyOf
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireMoney
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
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
@LoggedEntity
@Entity
@Table(name = "unlisted_products")
@IdClass(DbUnlistedProduct.PrimaryKey::class)
internal class DbUnlistedProduct :
    DbExposedEntity<UNLISTED_PRODUCT>,
    DbTimestampedEntity(),
    Wireable<UnlistedProduct> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbUnlistedProduct> {
        @Column(name = "token")
        private lateinit var token: Token<UNLISTED_PRODUCT>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<UNLISTED_PRODUCT>
        protected set

    @Transient
    override val id: Id<DbUnlistedProduct> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column(name = "brand_token", updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(name = "retailer_token", updatable = false, nullable = false)
    lateinit var retailerToken: Token<RETAILER>
        protected set

    @Column(name = "brand_order_token", nullable = true)
    var brandOrderToken: Token<BRAND_ORDER>? = null
        protected set

    @Column(name = "cart_token", updatable = true, nullable = false)
    lateinit var cartToken: Token<CART>
        protected set

    @Column(name = "product_token", nullable = true)
    var productToken: Token<PRODUCT>? = null
        protected set

    @Column(name = "state")
    @Enumerated(EnumType.STRING)
    lateinit var state: UnlistedProduct.State
        protected set

    @Column(name = "name")
    lateinit var name: String
        protected set

    @Column(name = "quantity")
    var quantity: Long = 0
        protected set

    @Column(name = "wholesale_price_cents", nullable = true)
    var wholesalePriceCents: Long? = null
        protected set

    @Column(name = "price_currency", nullable = true)
    var priceCurrency: CurrencyUnit? = null

    val wholesalePrice: FaireMoney?
        get() = wholesalePriceCents?.let { moneyOf(it, priceCurrency ?: CurrencyUnit.USD) }

    @Column(name = "url")
    lateinit var url: String
        protected set

    override fun toWire(wireAdapter: WireAdapter): UnlistedProduct {
        return UnlistedProduct(
            token = token.id,
            brandToken = brandToken.id,
            retailerToken = retailerToken.id,
            brandOrderToken = brandOrderToken?.id,
            productToken = productToken?.id,
            cartToken = cartToken.id,
            state = state,
            name = name,
            quantity = quantity,
            wholesalePrice = wholesalePrice,
            url = url,
        )
    }

    fun order(brandOrderToken: Token<BRAND_ORDER>) {
        requireRequest(state == UnlistedProduct.State.CREATED) {
            "Unlisted product must be in state CREATED to be ordered"
        }

        this.brandOrderToken = brandOrderToken
        state = UnlistedProduct.State.ORDERED
    }

    fun associate(brandOrderToken: Token<BRAND_ORDER>) {
        requireRequest(state == UnlistedProduct.State.CREATED || state == UnlistedProduct.State.ORDERED) {
            "Unlisted product must be in state CREATED or ORDERED to be associated"
        }

        this.brandOrderToken = brandOrderToken
        state = UnlistedProduct.State.ORDERED
    }

    fun reject() {
        requireRequest(state == UnlistedProduct.State.ORDERED) {
            "Unlisted product must be in state ORDERED to be rejected"
        }

        state = UnlistedProduct.State.REJECTED
    }

    fun accept(productToken: Token<PRODUCT>) {
        requireRequest(state == UnlistedProduct.State.ORDERED) {
            "Unlisted product must be in state ORDERED to be accepted"
        }

        this.productToken = productToken
        state = UnlistedProduct.State.ACCEPTED
    }

    fun delete() {
        requireRequest(state == UnlistedProduct.State.CREATED) {
            "Unlisted product must be in state CREATED to be deleted"
        }
        this.state = UnlistedProduct.State.DELETED
    }

    fun update(
        name: String,
        quantity: Long,
        url: String,
        wholesalePrice: FaireMoney? = null,
    ) {
        requireRequest(state == UnlistedProduct.State.CREATED) {
            "Unlisted product must be in state CREATED to be updated"
        }

        this.name = name
        this.quantity = quantity
        this.wholesalePriceCents = wholesalePrice?.amountCents
        this.priceCurrency = wholesalePrice?.currencyUnit()
        this.url = url
    }

    fun moveToAnotherCart(cartToken: Token<CART>) {
        requireRequest(state == UnlistedProduct.State.CREATED || state == UnlistedProduct.State.ORDERED) {
            "Unlisted product must be in state CREATED or ORDERED to be moved to another cart"
        }

        this.cartToken = cartToken
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            cartToken: Token<CART>,
            brandToken: Token<BRAND>,
            retailerToken: Token<RETAILER>,
            name: String,
            quantity: Long,
            url: String,
            wholesalePrice: FaireMoney? = null,
        ): DbUnlistedProduct {
            val dbUnlistedProduct = DbUnlistedProduct().apply {
                this.token = Token.generate()
                this.cartToken = cartToken
                this.brandToken = brandToken
                this.retailerToken = retailerToken
                this.state = UnlistedProduct.State.CREATED
                this.name = name
                this.quantity = quantity
                this.wholesalePriceCents = wholesalePrice?.amountCents
                this.priceCurrency = wholesalePrice?.currencyUnit()
                this.url = url
            }

            session.save(dbUnlistedProduct)
            return dbUnlistedProduct
        }
    }
}
