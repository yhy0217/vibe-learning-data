package com.faire.carts.persistence

import com.faire.carts.CartItemEvent
import com.faire.carts.CartItemForTotalPriceConversion
import com.faire.carts.LeanCartItem
import com.faire.carts.getCartItemKey
import com.faire.carts.issues.CartItemForCartItemIssuesService
import com.faire.carts.toLeanCartItemProto
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.cache.Cacheable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.WireCacheConfig
import com.faire.core.cache.getProtoAdapter
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.ServiceOwnedEntity
import com.faire.persistence.WriteSession
import com.faire.proto.data.CartItem
import com.faire.proto.data.CartItemWithoutProductFields
import com.faire.proto.data.FaireMoney
import com.faire.shipments.CartItemForShippingCostEstimation
import com.faire.yawn.YawnEntity
import com.squareup.wire.ProtoAdapter
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction.IGNORE
import org.hibernate.annotations.ValueGenerationType
import org.hibernate.tuple.AnnotationValueGeneration
import org.hibernate.tuple.GenerationTiming
import org.hibernate.tuple.ValueGenerator
import org.jetbrains.annotations.VisibleForTesting
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version
import com.faire.carts.proto.LeanCartItem as LeanCartItemProto

@YawnEntity
@TagProductArea(ProductArea.CART)
@ServiceOwnedEntity
@LoggedEntity
@Entity
@Table(name = "cart_items")
@IdClass(DbCartItem.PrimaryKey::class)
internal class DbCartItem internal constructor() :
    DbExposedEntity<CART_ITEM>,
    DbTimestampedEntity(),
    PublishableEntity<CartItemEvent>,
    Cacheable<CART_ITEM, CartItemWithoutProductFields> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbCartItem> {
        // The actual PK in cockroach is (cart_token, token).
        @Column(name = "token")
        private lateinit var token: Token<CART_ITEM>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<CART_ITEM>

    @Column
    override lateinit var id: Id<DbCartItem>

    @Column
    @Version
    override var version: Long = 0
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cart_token", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var cart: DbCart

    @Column(name = "cart_token", nullable = false)
    lateinit var cartToken: Token<CART>

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_cart_token", referencedColumnName = "token", insertable = false, updatable = false, nullable = false)
    lateinit var brandCart: DbBrandCart

    @Column(name = "brand_cart_token", nullable = false)
    lateinit var brandCartToken: Token<BRAND_CART>

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var brand: DbBrand

    @Column(name = "brand_token", nullable = false, updatable = false)
    lateinit var brandToken: Token<BRAND>

    @Column(name = "product_token", nullable = false, updatable = false)
    lateinit var productToken: Token<PRODUCT>

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(insertable = false, updatable = false)
    lateinit var product: DbProduct

    @Column(name = "product_option_token", nullable = false, updatable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>

    @ManyToOne(fetch = FetchType.LAZY)
    @NotFound(action = IGNORE)
    @JoinColumn(name = "product_collection_token", referencedColumnName = "token", insertable = false, updatable = false)
    var productCollection: DbProductCollection? = null

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(insertable = false, updatable = false)
    lateinit var productOption: DbProductOption

    @Column(name = "product_collection_token", updatable = false)
    var productCollectionToken: Token<PREPACK>? = null

    @Column(nullable = false)
    var priceCents: Long = 0
        protected set
        @Deprecated(
            "Deprecated from public use - for that use singleItemPrice instead. " +
                "Private usage of this field is not deprecated.",
        ) get

    @Column(nullable = false)
    protected var retailPriceCents: Long = 0

    @Column(nullable = false)
    var currency: CurrencyUnit = USD
        protected set

    @Column(nullable = false)
    var quantity: Long = 0
        protected set

    fun updateQuantity(quantity: Long) {
        require(quantity >= 0) { "Quantity must not be negative" }
        val oldQuantity = this.quantity
        this.quantity = quantity
        if (quantity == 0L) {
            savedForLater = false
        }
        // TODO(sumit): This can lead to performance issues as we perform an operation on the brandCart for every item.
        //  We should batch these operations if possible.
        this.brandCart.onItemQuantityUpdated(this, oldQuantity)
    }

    @Column(nullable = false)
    var includesTester = false
        protected set

    @Column
    var testerPriceCents: Long? = null
        protected set

  /*
   * This value is updated every time the quantity goes from 0 to a positive number (and quantity cannot be negative).
   */
    @Column
    lateinit var addedToCartAt: DateTime

    @Column
    var lastModifiedByRetailerAt: DateTime? = null

    @Column
    var checkedOutAt: DateTime? = null

    @Column
    override lateinit var createdAt: DateTime

    @Column
    override lateinit var updatedAt: DateTime

    @OneToMany(fetch = FetchType.LAZY, targetEntity = DbItemCustomization::class)
    @JoinColumn(name = "cart_item_token")
    var customizations: MutableSet<DbItemCustomization> = mutableSetOf()

    /**
     * Cross border duties and taxes estimates
     */
    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "cart_item_token", referencedColumnName = "token", updatable = false)
    var cartItemTaxDetails: MutableSet<DbCartItemTaxDetail> = mutableSetOf()

    @Column(name = "saved_for_later", nullable = false)
    var savedForLater: Boolean = false

    @Column(nullable = false)
    var selected: Boolean = true

    @HasPositiveQuantity
    @Column(insertable = false, updatable = false)
    var hasPositiveQuantity = true

    @VisibleForTesting
    fun updateCurrency(newCurrency: String) {
        currency = CurrencyUnit.of(newCurrency)
    }

    @VisibleForTesting
    fun setQuantityForTesting(quantity: Long) {
        this.quantity = quantity
    }

    @Deprecated("use totalPrice instead", replaceWith = ReplaceWith("#totalPrice"))
    val totalPriceCents: Long
        get() {
            return priceCents * quantity + (testerPriceCents?.takeIf { includesTester } ?: 0)
        }

    val appliedCustomizations: List<DbProductCustomization>
        get() = getAppliedCustomizations(product.getCustomizationsIncludingInactive())

    fun testerPrice(): FaireMoney {
        val testerPriceCents = testerPriceCents?.takeIf { includesTester } ?: 0
        return moneyOf(testerPriceCents, cart.retailer?.currencyUnit ?: USD)
    }

    @Transient
    override var isDirty: Boolean = false
        protected set

    override fun getCacheName(): String = WIRE_CACHE_NAME

    override fun setDirty() {
        this.isDirty = true
    }

    override fun incVersion() {
        this.version += 1
    }

    override fun protoAdapter(): ProtoAdapter<CartItemWithoutProductFields> = getProtoAdapter()

    fun setIncludesTesterAndPrice(includesTester: Boolean, testerPriceCents: Long?) {
        this.includesTester = includesTester
        if (!includesTester) {
            this.testerPriceCents = null
        } else {
            requireNotNull(testerPriceCents) { "Cannot retrieve tester price" }
            this.testerPriceCents = testerPriceCents
        }
    }

    fun removeTester() {
        this.includesTester = false
        this.testerPriceCents = null
    }

    val uniqueCustomizationKey: String
        get() {
            val productOptionToken = productOptionToken.id
            val customizationTokens = customizations.map { it.token }
            val productCollectionToken = productCollectionToken?.id
            return getCartItemKey(productOptionToken, productCollectionToken, customizationTokens)
        }

    fun setTaxDetails(session: WriteSession, taxDetails: Collection<DbTaxDetail>) {
        require(taxDetails.all { it.cartToken == this.cartToken })
        val taxDetailsTokens = taxDetails.mapToSet { it.token }

        // Identify existing tax details that do not need to be updated
        val existingTaxDetails = this.cartItemTaxDetails.filter { it.cid.taxDetailToken in taxDetailsTokens }.toSet()

        // Identify tax details that need to be removed
        val taxDetailsToBeRemoved = this.cartItemTaxDetails - existingTaxDetails

        // Identify tax details that need to be added
        val taxDetailsToBeAdded = taxDetailsTokens - existingTaxDetails.mapToSet { it.cid.taxDetailToken }

        // Remove tax details that are no longer needed
        for (taxDetailToBeRemoved in taxDetailsToBeRemoved) {
            session.delete(taxDetailToBeRemoved)
            this.cartItemTaxDetails.remove(taxDetailToBeRemoved)
        }

        // Add tax details that are needed
        for (taxDetailToBeAdded in taxDetailsToBeAdded) {
            val dbCartItemTaxDetail = DbCartItemTaxDetail.create(session, token, taxDetailToBeAdded)
            this.cartItemTaxDetails.add(dbCartItemTaxDetail)
        }
    }

    @Deprecated(
        message = "Potential currency mismatch with testerPrice always in retailer's currency, "
            + "use MoneyChanger#convertCartItemTotalPrice instead",
        replaceWith = ReplaceWith("MoneyChanger#convertCartItemTotalPrice"),
    )
    val totalPrice: FaireMoney
        get() = moneyOf(totalPriceCents, currency)

    val singleItemPrice: FaireMoney
        get() = moneyOf(priceCents, currency)

    val singleItemRetailPrice: FaireMoney
        get() {
            return moneyOf(retailPriceCents, currency)
        }
    val shippingRequestable: Boolean
        get() = !this.productOption.isPreorder() && this.quantity > 0

    fun setPrice(price: FaireMoney, retailPrice: FaireMoney) {
        require(price.currency == retailPrice.currency)

        this.priceCents = price.amountCents!!
        this.retailPriceCents = retailPrice.amountCents!!
        this.currency = CurrencyUnit.of(price.currency)
    }

    companion object {
        const val WIRE_CACHE_NAME = "carts-wire-cache:cart-items"
        private val WIRE_CACHE_LEVELS = setOf(
            WireCache.Companion.CacheLevel.Redis,
            WireCache.Companion.CacheLevel.Rds,
            WireCache.Companion.CacheLevel.Dynamo,
        )
        val WIRE_CACHE_CONFIG = WireCacheConfig(
            name = WIRE_CACHE_NAME,
            size = 100_000L,
            dynamoTable = "carts_wire_cache_cart_items",
            levels = WIRE_CACHE_LEVELS,
            isLocalizable = false,
        )
    }

    override fun parentEntities(): List<DbEntity> = listOf()

    override fun toWire(wireAdapter: WireAdapter): CartItemWithoutProductFields {
        val cartItem = CartItem(
            token = token.id,
            brandToken = brandToken.id,
            productToken = productToken.id,
            productOptionToken = productOptionToken.id,
            productCollectionToken = productCollectionToken?.id,
            priceCents = priceCents,
            price = singleItemPrice,
            retailPrice = singleItemRetailPrice,
            totalPrice = totalPrice,
            quantity = quantity,
            includesTester = includesTester,
            testerPriceCents = testerPriceCents,
            testerPrice = if (testerPriceCents == null) null else testerPrice(),
            addedToCartAt = addedToCartAt.millis,
            lastModifiedByRetailerAt = lastModifiedByRetailerAt?.millis,
            checkedOutAt = checkedOutAt?.millis,
            customizations = customizationsInProductOrder().map { wireAdapter.toWire(it) },
            estimatedDutiesAndTaxesCents = if (cartItemTaxDetails.isEmpty()) {
                null
            } else {
                cartItemTaxDetails.sumOf { it.taxDetail.amountCents }
            },
            dutiesAndTaxesEstimates = cartItemTaxDetails.map { wireAdapter.toWire(it.taxDetail) },
            createdAt = createdAt.millis,
            updatedAt = updatedAt.millis,
            savedForLater = savedForLater,
            selected = selected,
        )
        return CartItemWithoutProductFields(cartItem)
    }

    override fun getEvent(wireAdapter: WireAdapter): CartItemEvent {
        return CartItemEvent(
            token = token,
            version = version,
            retailerToken = cart.retailerToken,
            brandToken = brandToken,
            cartToken = cartToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            quantity = quantity,
            price = singleItemPrice,
            testerPrice = testerPrice(),
            includesTester = includesTester,
            checkedOutAt = checkedOutAt,
            createdAt = createdAt,
            updatedAt = updatedAt,
            savedForLater = savedForLater,
            addedToCartAt = addedToCartAt,
            productCollectionToken = productCollectionToken,
        )
    }

    fun toLeanCartItemProto(): LeanCartItemProto {
        return toLeanCartItem(hasCustomizations = customizations.isNotEmpty()).toLeanCartItemProto()
    }

    fun toLeanCartItem(hasCustomizations: Boolean): LeanCartItem {
        return LeanCartItem(
            token = token,
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            productCollectionToken = productCollectionToken,
            taxDetailTokens = cartItemTaxDetails.map { it.cid.taxDetailToken },
            price = this.singleItemPrice,
            retailPrice = this.singleItemRetailPrice,
            testerPrice = this.testerPrice(),
            includesTester = this.includesTester,
            quantity = this.quantity,
            savedForLater = this.savedForLater,
            addedToCartAt = this.addedToCartAt,
            lastModifiedByRetailerAt = this.lastModifiedByRetailerAt,
            updatedAt = this.updatedAt,
            hasCustomizations = hasCustomizations,
        )
    }

    fun toCartItemForTotalPriceConversion(): CartItemForTotalPriceConversion {
        return CartItemForTotalPriceConversion(
            price = this.singleItemPrice,
            quantity = this.quantity,
            includesTester = this.includesTester,
            testerPrice = this.testerPrice(),
        )
    }

    fun toCartItemForCartItemIssuesService(): CartItemForCartItemIssuesService {
        return CartItemForCartItemIssuesService(
            token = token,
            cartItemVersion = version,
            cartToken = cartToken,
        )
    }

    fun toCartItemForShippingCostEstimation(): CartItemForShippingCostEstimation {
        return CartItemForShippingCostEstimation(
            token = token,
            brandToken = brandToken,
            cartToken = cartToken,
            product = productToken,
            productOptionToken = productOptionToken,
            quantity = quantity,
            shippingWindow = productOption.getExpectedShipWindow(),
        )
    }

    fun isEqualTo(item: DbCartItem): Boolean {
        return productOptionToken == item.productOptionToken && uniqueCustomizationKey == item.uniqueCustomizationKey
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            token: Token<CART_ITEM>,
            dbCart: DbCart,
            dbBrandCart: DbBrandCart,
            isCustomProduct: Boolean,
            brandToken: Token<BRAND>,
            productToken: Token<PRODUCT>,
            productOptionToken: Token<PRODUCT_OPTION>,
            price: FaireMoney,
            retailPrice: FaireMoney,
            quantity: Long,
            includesTester: Boolean,
            testerPriceCents: Long?,
            addedToCartAt: DateTime,
            productCollectionToken: Token<PREPACK>?,
            savedForLater: Boolean,
            selected: Boolean,
        ): DbCartItem {
            require(price.amountCents!! > 0 || (price.amountCents == 0L && isCustomProduct))
            require(dbCart.token == dbBrandCart.cartToken) {
                "can't create $token, brandCart cartToken ${dbBrandCart.cartToken} doesn't match cart token ${dbCart.token}"
            }

            val dbProductOption = ProductOptionQueries.findByToken(session, productOptionToken)
            val dbProductCollection = productCollectionToken?.let { ProductCollectionQueries.findByToken(session, it) }

            val dbCartItem = DbCartItem().apply {
                id = Id.generate()
                this.token = token
                this.cart = dbCart
                this.cartToken = dbCart.token
                this.brandCart = dbBrandCart
                this.brandCartToken = dbBrandCart.token
                this.productOption = dbProductOption
                this.productOptionToken = productOptionToken
                this.productCollection = dbProductCollection
                this.productCollectionToken = productCollectionToken
                this.product = dbProductOption.product
                this.productToken = productToken
                this.brand = this.product.brand
                this.brandToken = brandToken

                setPrice(price, retailPrice)
                this.addedToCartAt = addedToCartAt
                this.quantity = quantity
                this.savedForLater = savedForLater
                this.selected = selected

                setIncludesTesterAndPrice(includesTester, testerPriceCents)
            }

            session.save(dbCartItem)
            session.flush()

            // add to brandCart right away, so we can use dbBrandCart.items without a reload.
            dbBrandCart.addItem(dbCartItem)

            return dbCartItem
        }
    }

    private fun customizationsInProductOrder(): List<DbItemCustomization> {
        if (customizations.size < 2) {
            return customizations.toList()
        }
        val positionByProductCustomizationToken = product.getCustomizationsIncludingInactive()
            .withIndex()
            .associate { (position, productCustomization) -> productCustomization.token to position }
        return customizations.sortedWith(
            compareBy(
                { positionByProductCustomizationToken[it.productCustomizationToken] ?: Int.MAX_VALUE },
                { it.token.id },
            ),
        )
    }

    fun getAppliedCustomizations(productCustomizations: List<DbProductCustomization>): List<DbProductCustomization> {
        return productCustomizations.filter { dbProductCustomization ->
            customizations.any { it.productCustomizationToken == dbProductCustomization.token }
        }
    }
}

// The field cart_items.has_positive_quantity is defined as (quantity > 0) and generated by the DB when inserting
// or updating a row. However, to save Hibernate the round-trip of SELECTing the field after writing it, we specify
// the logic at the app layer here.
@ValueGenerationType(generatedBy = HasPositiveQuantityGeneration::class)
@Target(AnnotationTarget.FIELD)
internal annotation class HasPositiveQuantity

internal class HasPositiveQuantityGeneration : AnnotationValueGeneration<HasPositiveQuantity> {
    private val generator = ValueGenerator { _, owner ->
        val dbCartItem = owner as DbCartItem
        dbCartItem.quantity > 0
    }

    override fun getValueGenerator(): ValueGenerator<Boolean> = generator
    override fun getGenerationTiming(): GenerationTiming = GenerationTiming.ALWAYS
    override fun referenceColumnInSql(): Boolean = false
    override fun getDatabaseGeneratedReferencedColumnValue(): String? = null
    override fun initialize(annotation: HasPositiveQuantity?, propertyType: Class<*>?) {
    }
}
