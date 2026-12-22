package com.faire.carts.persistence

import com.faire.address.Country
import com.faire.carts.v2.CartProduct
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductLocalizedDataEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.protos.ShippingWindow
import com.faire.localization.DynamoLocalizable
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.BatchSize
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction.IGNORE
import org.joda.time.DateTime
import java.io.Serializable
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.OrderBy
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@LoggedEntity
@Entity
@Table(name = "products")
@IdClass(DbProduct.PrimaryKey::class)
@BatchSize(size = 100)
internal class DbProduct :
    DbExposedEntity<PRODUCT>,
    DbReplicatedEntity<ProductEvent>,
    DynamoLocalizable {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbProduct> {
        @Column(name = "token")
        private lateinit var token: Token<PRODUCT>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT>
        protected set

    @Transient
    override val id: Id<DbProduct> = Id.of(0)

    @Column
    @Version
    override var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @NotFound(action = IGNORE)
    @JoinColumn(name = "brand_token", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var brand: DbBrand

    @Column(name = "brand_token")
    lateinit var brandToken: Token<BRAND>
        protected set

    @RecomputeCartItemIssuesOnUpdate
    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var lifecycleState: Product.LifecycleState
        protected set

    val isDeleted: Boolean
        get() = lifecycleState == Product.LifecycleState.SOFT_DELETED

    @RecomputeCartItemIssuesOnUpdate
    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var state: Product.State

    @Column(nullable = false)
    var preorderable = false

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_token")
    @OrderBy("orderIndex ASC")
    private val customizations = mutableListOf<DbProductCustomization>()

    fun getActiveCustomizations(): List<DbProductCustomization> = customizations.filter { it.active }

    fun getCustomizationsIncludingInactive(): List<DbProductCustomization> = customizations

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_token")
    var testerPrices = mutableListOf<DbProductTesterPrice>()

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "best_image_token", insertable = false, updatable = false)
    var bestImage: DbImage? = null

    @Column(name = "best_image_token")
    var bestImageToken: Token<IMAGE>? = null

    @Column(name = "taxonomy_type_token")
    var taxonomyTypeToken: Token<TAXONOMY_TYPE>? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @NotFound(action = IGNORE)
    @JoinColumn(name = "taxonomy_type_token", insertable = false, updatable = false)
    var taxonomyType: DbTaxonomyType? = null

    @Column(nullable = false)
    lateinit var name: String

    @LocalizableStringIdField(
        sourceProperty = "name",
        field = LocalizableField.PRODUCTS__NAME,
    )
    @Column(nullable = true)
    var nameLocalizableStringId: LocalizableStringIdentifier? = null

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_token", referencedColumnName = "token")
    var localizedData = mutableListOf<DbLocalizedData>()

    @Column
    var expectedShipDate: DateTime? = null

    @Column
    var expectedShipWindowDays: Int? = null

    fun getExpectedShipWindow(): ShippingWindow? {
        return ShippingWindow.from(expectedShipDate, expectedShipWindowDays)
    }

    @RecomputeCartItemIssuesOnUpdate
    @Column(nullable = false)
    var minOrderQuantity: Long = 0

    @RecomputeCartItemIssuesOnUpdate
    @Column(nullable = false)
    var perStyleMinOrderQuantity: Long = 0

    fun isOpenSizing(): Boolean {
        return perStyleMinOrderQuantity > 0
    }

    @RecomputeCartItemIssuesOnUpdate
    @Column(nullable = false)
    var unitMultiplier: Long = 0

    @Column(nullable = false)
    var allowSalesWhenOutOfStock = false

    @Column
    @Enumerated(EnumType.STRING)
    var nonReturnableReason: Product.NonReturnableReason? = null

    @Column
    var custom = false

    @Column
    var makerBestSeller: Boolean = false

    @Column
    var firstPurchasableAt: DateTime? = null

    @Column
    @Enumerated(EnumType.STRING)
    var madeInCountry: Country? = null

    @Column
    @Enumerated(EnumType.STRING)
    var merchandisingType: Product.MerchandisingType? = null

    val isForSale: Boolean
        get() = lifecycleState == Product.LifecycleState.PUBLISHED && state == Product.State.FOR_SALE

    val isSalesPaused: Boolean
        get() = lifecycleState == Product.LifecycleState.PUBLISHED && state == Product.State.SALES_PAUSED

    override fun rootEntityToken(): Token<PRODUCT> = token

    override fun sync(event: ProductEvent) {
        token = event.token
        brandToken = event.brandToken
        lifecycleState = event.lifecycleState
        state = event.state
        preorderable = event.preorderable
        taxonomyTypeToken = event.taxonomyTypeToken
        name = event.name
        nameLocalizableStringId = event.nameLocalizableStringId
        expectedShipDate = event.expectedShipDate
        expectedShipWindowDays = event.expectedShipWindowDays
        minOrderQuantity = event.minOrderQuantity
        perStyleMinOrderQuantity = event.perStyleMinOrderQuantity
        unitMultiplier = event.unitMultiplier
        allowSalesWhenOutOfStock = event.allowSalesWhenOutOfStock
        nonReturnableReason = event.nonReturnableReason
        custom = event.custom
        makerBestSeller = event.makerBestSeller
        firstPurchasableAt = event.firstPurchasableAt
        madeInCountry = event.madeInCountry
        merchandisingType = event.merchandisingType
    }

    override fun syncChildEntities(
        session: WriteSession,
        event: ProductEvent,
    ) {
        syncBestImage(session, event.bestImage)
        syncCustomizations(session, event)
        syncTesterPrices(session, event)
    }

    override fun initialize(session: WriteSession, event: ProductEvent) = Unit

    // We don't delete images that are detached from the product here since they can still be referenced by product
    // options. This may create some orphaned images in the DB, but we can always write a task to clean them up
    // periodically if it becomes an issue. Backend doesn't do much to delete orphaned images either.
    private fun syncBestImage(session: WriteSession, newBestImage: Image?) {
        // DbImage creation is deferred to MaybeCreateImageJob.
        bestImageToken = newBestImage?.token?.toToken()
    }

    private fun syncCustomizations(session: WriteSession, event: ProductEvent) {
        syncChildCollection(
            session,
            customizations,
            event.customizations.associateBy { it.token },
            { child -> child.token },
            { productEventCustomization ->
                DbProductCustomization.Factory.create(
                    session = session,
                    product = this,
                    event = productEventCustomization,
                )
            },
        )
    }

    private fun syncTesterPrices(session: WriteSession, event: ProductEvent) {
        syncChildCollection(
            session,
            testerPrices,
            event.testerPrices.associateBy { price ->
                ProductTesterPriceId(
                    event.token,
                    price.country?.name ?: "",
                    price.countryGroup?.name ?: "",
                )
            },
            { child -> child.cid.copy(id = Id.of(0)) },
            { testerPrice ->
                DbProductTesterPrice.Factory.create(session, this, testerPrice)
            },
        )
    }

    fun toCartProduct(
        wireAdapter: WireAdapter,
        bestImage: Image?,
        images: List<Image>,
    ): CartProduct {
        return CartProduct(
            token = token,
            brandToken = brandToken,
            untranslatedName = name,
            name = null, // Cannot populate this during event replication
            taxonomyTypeToken = taxonomyTypeToken,
            isOpenSizing = isOpenSizing(),
            perStyleMinOrderQuantity = perStyleMinOrderQuantity,
            unitMultiplier = unitMultiplier,
            minOrderQuantity = minOrderQuantity,
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
            nonReturnableReason = nonReturnableReason,
            customizations = getActiveCustomizations().map { it.toCartProductCustomization(wireAdapter) },
            bestImage = bestImage,
            preorderable = preorderable,
            expectedShipWindow = getExpectedShipWindow(),
            custom = custom,
            isDeleted = isDeleted,
            testerPrices = testerPrices.map { wireAdapter.toWire(it) },
            makerBestSeller = makerBestSeller,
            firstPurchasableAt = firstPurchasableAt,
            merchandisingType = merchandisingType,
            madeInCountry = madeInCountry,
            isSalesPaused = isSalesPaused,
            lifecycleState = lifecycleState,
            images = images,
        )
    }

    @Embeddable
    internal data class ProductLocalizedDataId(
        @Column(name = "product_token")
        var productToken: Token<PRODUCT>,

        @Column(name = "locale_id")
        var localeId: LocaleKey,

        @Transient
        override val id: Id<DbLocalizedData> = Id.of(0),
    ) : CompositeId<DbLocalizedData>

    @YawnEntity
    @Entity
    @Table(name = "products_localized_data")
    internal class DbLocalizedData :
        DbReplicatedEntity<ProductLocalizedDataEvent>,
        DbCompositeKeyEntity<ProductLocalizedDataId, DbLocalizedData>,
        Serializable {
        @EmbeddedId
        override lateinit var cid: ProductLocalizedDataId
            protected set

        @Column
        @Version
        protected var version: Long = 0

        @Column
        override var sourceVersion: Long = 0

        @Column(name = "locale_id", updatable = false, insertable = false)
        lateinit var localeId: LocaleKey
            protected set

        @Column(name = "product_token", updatable = false, insertable = false)
        lateinit var productToken: Token<PRODUCT>
            protected set

        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn(name = "product_token", referencedColumnName = "token", insertable = false, updatable = false)
        lateinit var product: DbProduct

        @Column
        lateinit var name: String

        override fun sync(event: ProductLocalizedDataEvent) {
            cid = ProductLocalizedDataId(event.parentToken, event.localeKey)
            localeId = event.localeKey
            productToken = event.parentToken
            name = event.nameTranslation.text
        }

        override fun initialize(session: WriteSession, event: ProductLocalizedDataEvent) = Unit
    }
}
