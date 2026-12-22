package com.faire.carts.persistence

import com.faire.address.toPriceRegion
import com.faire.carts.pricing.ProductOptionForPriceProvider
import com.faire.carts.v2.CartProductOption
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.protos.ShippingWindow
import com.faire.core.protos.getPriceGeoConstraint
import com.faire.localization.LocaleKey
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.product.GlobalTradeItemNumber
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType
import com.faire.shipments.ProductOptionForShippingCostEstimation
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction.IGNORE
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType.STRING
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@LoggedEntity
@Entity
@Table(name = "product_options")
@IdClass(DbProductOption.PrimaryKey::class)
internal class DbProductOption :
    DbExposedEntity<PRODUCT_OPTION>,
    DbReplicatedEntity<ProductOptionEvent> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbProductOption> {
        @Column(name = "token")
        private lateinit var token: Token<PRODUCT_OPTION>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT_OPTION>
        protected set

    @Transient
    override val id: Id<DbProductOption> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @NotFound(action = IGNORE)
    @JoinColumn(name = "product_token", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var product: DbProduct

    @Column(name = "product_token")
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(name = "brand_token")
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    var brandCode: String? = null

    @Column
    var globalTradeItemNumber: GlobalTradeItemNumber? = null

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_option_token", referencedColumnName = "token", updatable = false)
    var prices = mutableListOf<DbProductOptionPrice>()

    @RecomputeCartItemIssuesOnUpdate
    @Column
    @Enumerated(STRING)
    var orderabilityType: OrderabilityType? = null

    @Column
    var expectedShipDate: DateTime? = null

    @Column
    var expectedShipWindowDays: Long? = null

    val isPublished: Boolean
        get() = lifecycleState == Product.LifecycleState.PUBLISHED

    val isUnPublished: Boolean
        get() = lifecycleState == Product.LifecycleState.UNPUBLISHED

    val isDeleted: Boolean
        get() = lifecycleState == Product.LifecycleState.SOFT_DELETED

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_option_token", referencedColumnName = "token", insertable = false, updatable = false)
    private var productOptionInventoryUnits = mutableListOf<DbProductOptionInventoryUnit>()

    val availableUnits: Long?
        get() {
            return getAvailableUnits(productOptionInventoryUnits)
        }

    @Column(name = "best_image_token")
    var bestImageToken: Token<IMAGE>? = null

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_option_token", referencedColumnName = "token", updatable = false)
    var localizedVariationFields = mutableSetOf<DbProductOptionLocalizedVariationFields>()
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_option_token", referencedColumnName = "token", updatable = false)
    var variations = mutableListOf<DbProductOptionVariation>()
        protected set

    @Column
    @Enumerated(STRING)
    @RecomputeCartItemIssuesOnUpdate
    lateinit var lifecycleState: Product.LifecycleState

    @RecomputeCartItemIssuesOnUpdate
    @Column
    @Enumerated(STRING)
    lateinit var state: Product.State
        protected set

    @RecomputeCartItemIssuesOnUpdate
    @Column
    var hasTesters: Boolean? = false

    @RecomputeCartItemIssuesOnUpdate
    @Column
    var soldInPrePacks: Boolean? = false

    @Column
    lateinit var name: String

    @Column
    var tariffCode: String? = null

    @Column
    var predictedTariffCode: String? = null

    @Column
    var sizeIndex: Int? = null

    @OneToOne(fetch = FetchType.LAZY, optional = true, orphanRemoval = true)
    @JoinColumn
    var physicalMeasurements: DbPhysicalMeasurements? = null

    @OneToOne(fetch = FetchType.LAZY, optional = true, orphanRemoval = true)
    @JoinColumn
    var caseMeasurements: DbPhysicalMeasurements? = null

    val isForSale: Boolean
        get() = lifecycleState == Product.LifecycleState.PUBLISHED && state == Product.State.FOR_SALE

    val isSalesPaused: Boolean
        get() = lifecycleState == Product.LifecycleState.PUBLISHED && state == Product.State.SALES_PAUSED

    fun isPreorder(): Boolean {
        return orderabilityType == ProductOption.OrderabilityType.PREORDER
    }

    override fun sync(event: ProductOptionEvent) {
        token = event.token
        productToken = event.productToken
        brandToken = event.brandToken
        brandCode = event.brandCode
        orderabilityType = event.orderabilityType
        expectedShipDate = event.expectedShipDate
        expectedShipWindowDays = event.expectedShipWindowDays?.toLong()
        lifecycleState = event.lifecycleState
        state = event.state
        hasTesters = event.hasTesters
        soldInPrePacks = event.soldInPrePacks
        name = event.name
        tariffCode = event.tariffCode
        predictedTariffCode = event.predictedTariffCode
        sizeIndex = event.sizeIndex
        globalTradeItemNumber = event.globalTradeItemNumber
    }

    // We don't delete images that are detached from the product here since they can still be referenced by product
    // options. This may create some orphaned images in the DB, but we can always write a task to clean them up
    // periodically if it becomes an issue. Backend doesn't do much to delete orphaned images either.
    override fun syncChildEntities(session: WriteSession, event: ProductOptionEvent) {
        // The best image of a product option often comes from the product's best image, so it may already exist

        // We're running into contention creating images here, so image creation is deferred to MaybeCreateImageJob
        bestImageToken = event.bestImage?.token?.toToken()

        syncPrices(session, event)
        syncLocalizedVariationFields(session, event.variationFieldsByLocale)
        syncVariations(session, event.productVariations)
        syncMeasurements(session, event)
    }

    override fun initialize(session: WriteSession, event: ProductOptionEvent) = Unit

    private fun syncPrices(session: WriteSession, event: ProductOptionEvent) {
        val priceEventsById = event.prices.associateBy { price ->
            ProductOptionPriceId(
                productOptionToken = event.token,
                priceRegion = price.getPriceGeoConstraint().toPriceRegion(),
            )
        }
        val priceId = { child: DbProductOptionPrice -> child.cid.copy(id = Id.of(0)) }
        syncChildCollection(
            session,
            prices,
            priceEventsById,
            priceId,
            { price -> DbProductOptionPrice.Factory.create(session, this, price) },
        )
        prices.removeAll { priceId(it) !in priceEventsById }
    }

    // Intentionally does NOT mutate the in-memory `localizedVariationFields` collection.
    // Mutating it would mark this DbProductOption dirty and force Hibernate to issue an
    // `UPDATE product_options` with optimistic locking, which races with concurrent
    // product-option replication writes and produces CRDB WriteTooOldError / RWUI retries
    // (FD-294854). The in-memory state will be stale until the entity is reloaded; no carts
    // code reads this collection in the same transaction as a write.
    fun syncLocalizedVariationFields(
        session: WriteSession,
        variationFieldsByLocale: Map<LocaleKey, VariationFields>,
    ) {
        val existingByLocale = localizedVariationFields.associateBy { it.cid.localeId }
        for ((localeKey, variationFields) in variationFieldsByLocale) {
            val existingField = existingByLocale[localeKey]
            if (existingField != null) {
                existingField.sync(variationFields)
            } else {
                DbProductOptionLocalizedVariationFields.Factory.create(session, token, localeKey, variationFields)
            }
        }
        // Pretty unlikely for us to remove a locale key but handling it anyway.
        for ((localeKey, existingField) in existingByLocale) {
            if (localeKey !in variationFieldsByLocale.keys) {
                session.delete(existingField)
            }
        }
    }

    fun syncVariations(session: WriteSession, productVariations: List<ProductOptionEvent.ProductVariation>) {
        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = variations,
            createsAndUpdates = productVariations,
            getUniqueIdentifierFromInput = { it.name },
            getUniqueIdentifierFromDbEntity = { it.cid.name },
            createDbEntity = { variation ->
                variations.add(DbProductOptionVariation.Factory.create(session, token, variation))
            },
            updateDbEntity = { dbVariation, variation ->
                if (dbVariation.cid.value == variation.value) {
                    dbVariation.sync(variation)
                    session.update(dbVariation)
                } else {
                    // `value` is part of the row's primary key, so Hibernate won't persist an in-place change to
                    // it; replace the row instead.
                    session.delete(dbVariation)
                    variations.remove(dbVariation)
                    variations.add(DbProductOptionVariation.Factory.create(session, token, variation))
                }
            },
            deleteDbEntity = { dbVariation ->
                session.delete(dbVariation)
                variations.remove(dbVariation)
            },
        )
    }

    private fun syncMeasurements(session: WriteSession, event: ProductOptionEvent) {
        val measurement = event.physicalMeasurements
        if (measurement != null) {
            physicalMeasurements = DbPhysicalMeasurements.Factory.syncOrCreate(session, physicalMeasurements, measurement)
        }

        val caseMeasurements = event.caseMeasurements
        if (caseMeasurements != null) {
            this.caseMeasurements = DbPhysicalMeasurements.Factory.syncOrCreate(
                session,
                this.caseMeasurements,
                caseMeasurements,
            )
        }
    }

    fun getExpectedShipWindow(): ShippingWindow? {
        return ShippingWindow.from(expectedShipDate?.millis, expectedShipWindowDays)
    }

    fun toCartProductOption(wireAdapter: WireAdapter, bestImage: Image?): CartProductOption {
        return CartProductOption(
            token = token,
            untranslatedName = name,
            name = null, // Cannot populate this during event replication
            productToken = productToken,
            brandToken = brandToken,
            styleName = null, // Cannot populate this during event replication
            styleGroupName = null, // Cannot populate this during event replication
            orderabilityType = orderabilityType,
            isPreorder = isPreorder(),
            expectedShipWindow = getExpectedShipWindow(),
            isDeleted = isDeleted,
            lifecycleState = lifecycleState,
            hasTesters = hasTesters == true,
            isForSale = isForSale,
            tariffCode = tariffCode,
            predictedTariffCode = predictedTariffCode,
            prices = prices.map { wireAdapter.toWire(it) },
            brandCode = brandCode,
            isPrepack = soldInPrePacks == true,
            bestImage = bestImage,
            sizeIndex = sizeIndex,
            soldInPrePacks = soldInPrePacks,
            measurements = physicalMeasurements?.let { wireAdapter.toWire(it) },
            caseMeasurements = caseMeasurements?.let { wireAdapter.toWire(it) },
            isSalesPaused = state == Product.State.SALES_PAUSED,
        )
    }

    fun toProductOptionForPriceProvider(wireAdapter: WireAdapter): ProductOptionForPriceProvider {
        return ProductOptionForPriceProvider(
            token = token,
            brandToken = product.brand.token,
            prices = prices.map { wireAdapter.toWire(it) },
        )
    }

    fun toProductOptionForShippingCostEstimate(
        wireAdapter: WireAdapter,
    ): ProductOptionForShippingCostEstimation {
        return ProductOptionForShippingCostEstimation(
            token = token,
            brandToken = brandToken,
            soldInPrePacks = soldInPrePacks,
            orderabilityType = orderabilityType,
            expectedShippingDate = expectedShipDate,
            expectedShipWindowDays = expectedShipWindowDays,
            measurements = physicalMeasurements?.let { wireAdapter.toWire(it) },
            caseMeasurements = caseMeasurements?.let { wireAdapter.toWire(it) },
        )
    }

    companion object {
        fun getAvailableUnits(productOptionInventoryUnits: List<DbProductOptionInventoryUnit>): Long? {
            return when (val available = productOptionInventoryUnits.singleOrNull()?.availableUnits) {
                is InventoryQuantity.Quantity -> available.quantity
                is InventoryQuantity.Untracked, null -> null
            }
        }
    }
}
