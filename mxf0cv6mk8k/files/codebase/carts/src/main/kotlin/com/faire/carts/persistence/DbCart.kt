package com.faire.carts.persistence

import com.faire.carts.LeanCart
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.RETAILER
import com.faire.common.filterIf
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.augmentWithProductOptionFields
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.ServiceOwnedEntity
import com.faire.persistence.WriteSession
import com.faire.proto.data.Cart
import com.faire.proto.data.ProductOption
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version

private val logger = Logger.getLogger(ProductArea.CART)

@YawnEntity
@TagProductArea(ProductArea.CART)
@ServiceOwnedEntity
@LoggedEntity
@Entity
@Table(name = "carts")
@IdClass(DbCart.PrimaryKey::class)
internal class DbCart internal constructor() :
    DbExposedEntity<CART>,
    DbTimestampedEntity(),
    Wireable<Cart> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbCart> {
        @Column(name = "token")
        private lateinit var token: Token<CART>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<CART>

    @Column
    override lateinit var id: Id<DbCart>

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(name = "retailer_token")
    var retailerToken: Token<RETAILER>? = null

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(insertable = false, updatable = false)
    var retailer: DbRetailer? = null

    /**
     * The cart can only be edited while it is active. When the cart is added to an order,
     * it cannot be edited anymore and is de-activated.
     */
    @Column
    var active = false

    @Column
    override lateinit var createdAt: DateTime

    @Column
    override lateinit var updatedAt: DateTime

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "cart_token", referencedColumnName = "token")
    private var brandCarts: MutableList<DbBrandCart> = mutableListOf()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "cart_token", referencedColumnName = "token")
    private var items: MutableList<DbCartItem> = mutableListOf()

    @Column
    var isForPurchaseOrder: Boolean = false

    fun getRequestedShipDates(): Map<String, Long> {
        return brandCarts.getRequestedShipDates()
    }

    fun getBrandCarts(): List<DbBrandCart> {
        return brandCarts
    }

    fun getItems(includeDeleted: Boolean = false): Set<DbCartItem> {
        return items.asSequence().filterAndSort(includeDeleted).toSet()
    }

    private fun Sequence<DbCartItem>.filterAndSort(
        includeDeleted: Boolean = false,
    ): Sequence<DbCartItem> {
        return this.filterIf(!includeDeleted) { it.quantity > 0 }
            // Sorting in memory is better than in the load query because it avoids filesort and a temporary table
            .sortedBy { it.updatedAt }
    }

    fun addItem(dbNewItem: DbCartItem): DbCart {
        check(active) { "Cannot edit Non-active carts" }

        if (itemInCart(dbNewItem)) {
            /**
             * If this error is raised the source of the issue has likely
             * been solved in https://fairewholesale.atlassian.net/browse/FD-32515.
             * Not all instances were cleaned up, so you may have to delete the duplicate cart items.
             */
            logger.error(
                "Item already in cart, token = ${dbNewItem.token}" +
                    ", option token = ${dbNewItem.productOptionToken}" +
                    ", unique customization key = ${dbNewItem.uniqueCustomizationKey}",
            )
            throw AssertionError("Item already in cart! [${dbNewItem.token}]")
        }

        items.add(dbNewItem)
        return this
    }

    fun itemInCart(dbNewItem: DbCartItem): Boolean {
        return items.any { it.isEqualTo(dbNewItem) }
    }

    fun removeItem(dbCartItem: DbCartItem?) {
        items.remove(dbCartItem)
    }

    override fun toWire(wireAdapter: WireAdapter): Cart {
        val dbCartItems = getItems(includeDeleted = false)
        val productsByToken = dbCartItems.map { it.product }.associateBy { it.token }
        val wiredCartItems = wireAdapter.toWire(dbCartItems.toList())
            .associateBy { it.cartItem!!.token!!.toToken<CART_ITEM>() }
        val cartItems = dbCartItems.map { dbCartItem ->
            val product = productsByToken.getValue(dbCartItem.productToken)
            val productOption = dbCartItem.productOption

            return@map if (productOption.isDeleted) {
                // In backend, we fall back to product fields if the product option is deleted. This was done because soft
                // deleted product options don't get cached. In carts service we want to preserve this behavior so that we
                // can get identical behavior as backend, but in the future we might want to deprecate this code.
                wiredCartItems.getValue(dbCartItem.token).augmentWithProductOptionFields(
                    expectedShipDateMillis = product.expectedShipDate?.millis,
                    expectedShipWindowDays = product.expectedShipWindowDays?.toLong(),
                    allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock,
                    preorderable = product.preorderable,
                    stringTranslator = wireAdapter.getStringTranslator(),
                    dateFormatter = wireAdapter.getDateFormatter(),
                )
            } else {
                wiredCartItems.getValue(dbCartItem.token).augmentWithProductOptionFields(
                    expectedShipDateMillis = productOption.expectedShipDate?.millis,
                    expectedShipWindowDays = productOption.expectedShipWindowDays,
                    preorderable = productOption.orderabilityType == ProductOption.OrderabilityType.PREORDER,
                    allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock,
                    stringTranslator = wireAdapter.getStringTranslator(),
                    dateFormatter = wireAdapter.getDateFormatter(),
                )
            }
        }

        return Cart(
            token = token.id,
            items = cartItems,
            version = version,
            createdAt = createdAt.millis,
            updatedAt = updatedAt.millis,
        )
    }

    fun toLeanCart(
        filteredBrandCarts: List<DbBrandCart>,
        prefilteredCartItems: List<DbCartItem>,
        customizedCartItemTokens: Set<Token<CART_ITEM>>,
    ): LeanCart {
        val dbCartItems = prefilteredCartItems.asSequence().filterAndSort().toSet()
        return LeanCart(
            token = token,
            active = active,
            createdAt = createdAt,
            requestedShipDates = getRequestedShipDates(),
            items = dbCartItems.map { it.toLeanCartItem(hasCustomizations = it.token in customizedCartItemTokens) },
            brandTokenToBrandCarts = filteredBrandCarts.associate { it.brandToken to it.toLeanBrandCart() },
            retailerToken = retailerToken,
            isForPurchaseOrder = isForPurchaseOrder,
            version = version,
        )
    }

    companion object {
        fun create(
            session: WriteSession,
            retailerToken: Token<RETAILER>?,
            now: DateTime,
            cartToken: Token<CART>,
        ): DbCart {
            val dbCart = DbCart()
            dbCart.id = Id.generate()
            dbCart.token = cartToken
            dbCart.active = true // Newly created carts are always active.
            dbCart.retailerToken = retailerToken
            dbCart.createdAt = now
            dbCart.updatedAt = now
            session.save(dbCart)

            return dbCart
        }
    }
}
