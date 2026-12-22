package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductLocalizedDataEvent
import com.faire.common.Descriptions
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.cache.Cacheable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.WireCacheConfig
import com.faire.core.cache.refresh.RefreshWireCacheOnUpdate
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.protos.ProductAvailabilityStatusCalculator
import com.faire.core.protos.ShippingWindow
import com.faire.entity_version.child_entity.ExecuteParentUpdateOutOfBand
import com.faire.images.ProductImageViews
import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.DbLocalizableEntity
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.LocalizableStringIdentifierConverter
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.product.PricingGeoKey
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.languages.Language
import com.faire.yawn.YawnEntity
import com.squareup.wire.ProtoAdapter
import org.hibernate.annotations.BatchSize
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import org.joda.time.DateTime
import java.io.Serializable
import java.time.Duration
import javax.persistence.Column
import javax.persistence.Convert
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.JoinTable
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version
import com.faire.images.ProductImageOrderingAndSelection as ProductImages

@BatchSize(size = 100)
@YawnEntity
@Entity
@RefreshWireCacheOnUpdate
@ExecuteParentUpdateOutOfBand
@Table(name = "products")
internal class DbProduct :
    DbExposedEntity<PRODUCT>,
    DbReplicatedEntity<ProductEvent>,
    DbLocalizableEntity<DbProduct.DbLocalizedData>,
    DbTimestampedEntity(),
    SerializableForHibernateBugHHH7668,
    Cacheable<PRODUCT, LayoutProduct> {
    @Transient
    override val id: Id<DbProduct> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT>
        protected set

    @Column
    @Version
    override var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", referencedColumnName = "token", insertable = false, updatable = false)
    @NotFound(action = NotFoundAction.IGNORE)
    var brand: DbBrand? = null

    @Column(name = "brand_token", updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var lifecycleState: Product.LifecycleState
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var state: Product.State

    @Column(length = 32)
    @Enumerated(EnumType.STRING)
    var merchandisingType: Product.MerchandisingType? = null
        protected set

    @Column(nullable = false)
    var preorderable = false

    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "product_images",
        joinColumns = [JoinColumn(name = "product_token", referencedColumnName = "token")],
        inverseJoinColumns = [JoinColumn(name = "image_token")],
    )
    var images = mutableSetOf<DbLayoutImage>()

    @Column(nullable = true)
    var makerBestSeller: Boolean = false

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "taxonomy_type_token", referencedColumnName = "token", insertable = false, updatable = false)
    var taxonomyType: DbTaxonomyType? = null

    @Column(name = "taxonomy_type_token")
    var taxonomyTypeToken: Token<TAXONOMY_TYPE>? = null

    @Column(nullable = false, length = 255)
    lateinit var name: String

    @Column
    var machineTranslatedEnglishName: String? = null

    @Column(name = "description")
    var description: String? = null

    @Column
    var machineTranslatedEnglishDescription: String? = null

    @Column(name = "short_description")
    var shortDescription: String? = null

    @Column
    @Enumerated(EnumType.STRING)
    var madeInCountry: Country? = null

    @Column
    @Enumerated(EnumType.STRING)
    var nonReturnableReason: Product.NonReturnableReason? = null

    @LocalizableStringIdField(
        sourceProperty = "name",
        field = LocalizableField.PRODUCTS__NAME,
    )
    @Convert(converter = LocalizableStringIdentifierConverter::class)
    @Column(nullable = true)
    var nameLocalizableStringId: LocalizableStringIdentifier? = null

    @LocalizableStringIdField(
        sourceProperty = "description",
        field = LocalizableField.PRODUCTS__DESCRIPTION,
    )
    @Convert(converter = LocalizableStringIdentifierConverter::class)
    @Column(nullable = true)
    var descriptionLocalizableStringId: LocalizableStringIdentifier? = null

    @Convert(converter = LocalizableStringIdentifierConverter::class)
    @Column(nullable = true)
    var shortDescriptionLocalizableStringId: LocalizableStringIdentifier? = null

    /**
     * The English text to serve: machine-translated English when available, falling back to the source
     * string. Until the `ProductEvent` republish populates the MT columns they are null and the `name`
     * column still holds the MT-English value it holds today, so this returns the same string it does now.
     */
    fun getEnglishName(): String = machineTranslatedEnglishName?.takeIf { it.isNotBlank() } ?: name

    fun getEnglishDescription(): String? =
        machineTranslatedEnglishDescription?.takeIf { it.isNotBlank() } ?: description

    @Column(nullable = false)
    var hasActiveCustomizations: Boolean = false

    @Column
    var customizationTokens: String? = null

    @Column(nullable = true)
    var firstPurchasableAt: DateTime? = null

    @Column
    var backorderedUntilDate: DateTime? = null
        protected set

    @Column
    var expectedShipDate: DateTime? = null

    @Column
    var expectedShipWindowDays: Int? = null

    @Column
    var orderByDate: DateTime? = null

    @Column(nullable = false)
    var minOrderQuantity: Long = 0

    @Column(nullable = false)
    var perStyleMinOrderQuantity: Long = 0

    @Column(nullable = false)
    var unitMultiplier: Long = 0

    @Column(nullable = false)
    var allowSalesWhenOutOfStock = false

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_token", referencedColumnName = "token")
    private var _options = mutableListOf<DbProductOption>()

    val publishedOptions: List<DbProductOption>
        get() = _options.filter { it.lifecycleState == Product.LifecycleState.PUBLISHED }

    val nonDeletedOptions: List<DbProductOption>
        get() = _options
            .filter { it.lifecycleState != Product.LifecycleState.SOFT_DELETED }
            .sortedWith(compareBy({ it.createdAt?.millis ?: Long.MAX_VALUE }, { it.token.id }))

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_token", referencedColumnName = "token")
    private val productVariationMaps = mutableListOf<DbLayoutProductVariationMap>()

    val variationMap: DbLayoutProductVariationMap?
        get() = productVariationMaps.singleOrNull()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_token", referencedColumnName = "token")
    override var localizedData = mutableListOf<DbLocalizedData>()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_token", referencedColumnName = "token")
    val productOrderabilityCountsList = mutableListOf<DbLayoutProductOrderabilityCounts>()

    val productOrderabilityCounts: DbLayoutProductOrderabilityCounts?
        get() = productOrderabilityCountsList.singleOrNull()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
        nullable = false,
    )
    val testerPrices = mutableListOf<DbProductTesterPrice>()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
        nullable = false,
    )
    val customizations = mutableListOf<DbProductCustomization>()

    override fun getCacheName(): String = WIRE_CACHE_NAME

    @Transient
    override var isDirty: Boolean = false
        protected set

    override fun incVersion() {
        version++
    }

    override fun protoAdapter(): ProtoAdapter<LayoutProduct> = LayoutProduct.ADAPTER

    override fun setDirty() {
        isDirty = true
    }

    fun getWiredSortedImages(wireAdapter: WireAdapter): List<Image> {
        return ProductImages.orderImages(
            candidates = images.asProductImageCandidates(ProductImages.Relationship.DIRECT_PRODUCT),
            ordering = ProductImages.Ordering.PRODUCT_PROTO_IMAGE_LIST,
            imageView = ProductImageViews.dbImageEntity,
        ).map { image -> wireAdapter.toWire(image) }
    }

    override fun toWire(wireAdapter: WireAdapter): LayoutProduct {
        wireAdapter.validateContext()

        val purchasableOptions = nonDeletedOptions.filter { option ->
            ProductAvailabilityStatusCalculator.isPurchasable(
                lifecycleState = option.lifecycleState,
                saleState = option.state,
                allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
            )
        }

        val hasAtsAndPreorderOptions = productOrderabilityCounts?.let {
            it.immediatelyOrderableOptionsCount != 0L && it.preorderableOptionsCount != 0L
        } ?: false

        val hasMixedShipDates = when {
            !preorderable -> false
            hasAtsAndPreorderOptions -> true
            else -> {
                val shipWindows = purchasableOptions.mapNotNullToSet {
                    ShippingWindow.from(it.expectedShipDate?.millis ?: 0L, it.expectedShipWindowDays?.toLong() ?: 0L)
                }

                shipWindows.size > 1
            }
        }

        val hasPrePacksAvailable = purchasableOptions.any { it.soldInPrePacks == true }

        return LayoutProduct(
            token = token.id,
            brandToken = brandToken.id,
            originalBrandName = brand?.name,
            state = state,
            lifecycleState = lifecycleState,
            machineTranslatedEnglishName = machineTranslatedEnglishName,
            makerBestSeller = makerBestSeller,
            name = getEnglishName(),
            description = getEnglishDescription()?.let {
                Descriptions.truncate(it, Descriptions.MAX_PRODUCT_DESCRIPTION_LENGTH)
            },
            machineTranslatedEnglishDescription = machineTranslatedEnglishDescription?.let {
                Descriptions.truncate(it, Descriptions.MAX_PRODUCT_DESCRIPTION_LENGTH)
            },
            madeInCountry = madeInCountry?.name,
            nonReturnableReason = nonReturnableReason,

            // Keep this proto lean by avoid storing whole ProductOption data.
            optionTokens = nonDeletedOptions.map { it.token.id },
            variationMap = variationMap?.let { wireAdapter.toWire(it) },
            images = getWiredSortedImages(wireAdapter),
            version = version,
            createdAt = createdAt.millis,
            hasPrePacksAvailable = hasPrePacksAvailable,
            taxonomyType = taxonomyType?.toNonLocalizedWire(),
            taxonomyTypeToken = taxonomyTypeToken?.id,
            firstPurchasableAt = firstPurchasableAt?.millis,
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
            perStyleMinOrderQuantity = perStyleMinOrderQuantity,
            expectedShipDate = expectedShipDate?.millis,
            expectedShipWindowDays = expectedShipWindowDays?.toLong(),
            preorderable = preorderable,
            hasMixedShipDates = hasMixedShipDates,
            orderByDate = orderByDate?.millis,
            unitMultiplier = unitMultiplier,
            minOrderQuantity = minOrderQuantity,
            hasActiveCustomizations = hasActiveCustomizations,
            options = nonDeletedOptions.map { wireAdapter.toWire(it) },
            testerPrices = ProductTesterPriceOrder.sortByGeoConstraint(testerPrices.map { wireAdapter.toWire(it) }),
            customizations = ProductCustomizationOrder.sortByCustomizationOrder(customizations, customizationTokens) { it.token }
                .map { wireAdapter.toWire(it) },
        )
    }

    /**
     * Syncs the entity with the event data.
     * IMPORTANT: When adding new fields to this method, also update hasRelevantChanges() to include the new field.
     */
    override fun sync(event: ProductEvent) {
        lifecycleState = event.lifecycleState
        state = event.state
        merchandisingType = event.merchandisingType
        createdAt = event.createdAt
        preorderable = event.preorderable
        makerBestSeller = event.makerBestSeller
        brandToken = event.brandToken
        taxonomyTypeToken = event.taxonomyTypeToken
        name = event.name
        machineTranslatedEnglishName = event.machineTranslatedEnglishName
        description = event.description
        machineTranslatedEnglishDescription = event.machineTranslatedEnglishDescription
        madeInCountry = event.madeInCountry
        nonReturnableReason = event.nonReturnableReason
        nameLocalizableStringId = event.nameLocalizableStringId
        descriptionLocalizableStringId = event.descriptionLocalizableStringId
        hasActiveCustomizations = event.hasActiveCustomizations
        customizationTokens = ProductCustomizationOrder.encodeCustomizationOrder(event.customizations.map { it.token })
        firstPurchasableAt = event.firstPurchasableAt
        backorderedUntilDate = event.backorderedUntilDate
        expectedShipDate = event.expectedShipDate
        expectedShipWindowDays = event.expectedShipWindowDays
        orderByDate = event.extraDataForCatalogSync?.orderByDate
        shortDescription = event.extraDataForCatalogSync?.shortDescription
        shortDescriptionLocalizableStringId = event.extraDataForCatalogSync?.shortDescriptionLocalizableStringId
        minOrderQuantity = event.minOrderQuantity
        perStyleMinOrderQuantity = event.perStyleMinOrderQuantity
        unitMultiplier = event.unitMultiplier
        allowSalesWhenOutOfStock = event.allowSalesWhenOutOfStock
        sourceVersion = event.version
    }

    override fun syncChildEntities(
        session: WriteSession,
        event: ProductEvent,
    ) {
        val eventImages = event.images
        val newImages = DbLayoutImage.syncImages(session, images, eventImages.toSet())
        images.clear()
        images.addAll(newImages)

        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = testerPrices,
            createsAndUpdates = event.testerPrices,
            getUniqueIdentifierFromInput = { PricingGeoKey.of(it.country, it.countryGroup) },
            getUniqueIdentifierFromDbEntity = { it.geoKey },
            createDbEntity = { priceEvent ->
                DbProductTesterPrice.Factory.create(session, priceEvent, this)
            },
            updateDbEntity = { dbPrice, priceEvent ->
                dbPrice.sync(priceEvent)
                session.update(dbPrice)
            },
            deleteDbEntity = { session.delete(it) },
        )

        // We need this for wire cache bump version get affected before saving child entities
        session.flush()
    }

    override fun initialize(session: WriteSession, event: ProductEvent) {
        token = event.token
    }

    /**
     * Checks if the event contains changes to fields that we care about.
     * Ignores sourceVersion as it changes on every event but doesn't represent meaningful data changes.
     * This is used to skip unnecessary database updates when event data hasn't actually changed.
     *
     * IMPORTANT: This method must be kept in sync with sync() and syncChildEntities().
     * When adding new fields to those methods, also add them here.
     * Each field synced in sync() should have a corresponding comparison here.
     * Each child entity synced in syncChildEntities() should be checked via helper methods.
     */
    internal fun hasRelevantChanges(event: ProductEvent): Boolean {
        // Compare all fields that are synced in sync() method, except sourceVersion
        return lifecycleState != event.lifecycleState ||
            state != event.state ||
            merchandisingType != event.merchandisingType ||
            createdAt != event.createdAt ||
            preorderable != event.preorderable ||
            makerBestSeller != event.makerBestSeller ||
            brandToken != event.brandToken ||
            taxonomyTypeToken != event.taxonomyTypeToken ||
            name != event.name ||
            machineTranslatedEnglishName != event.machineTranslatedEnglishName ||
            description != event.description ||
            machineTranslatedEnglishDescription != event.machineTranslatedEnglishDescription ||
            madeInCountry != event.madeInCountry ||
            nonReturnableReason != event.nonReturnableReason ||
            nameLocalizableStringId != event.nameLocalizableStringId ||
            descriptionLocalizableStringId != event.descriptionLocalizableStringId ||
            hasActiveCustomizations != event.hasActiveCustomizations ||
            customizationTokens != ProductCustomizationOrder.encodeCustomizationOrder(event.customizations.map { it.token }) ||
            firstPurchasableAt != event.firstPurchasableAt ||
            backorderedUntilDate != event.backorderedUntilDate ||
            expectedShipDate != event.expectedShipDate ||
            expectedShipWindowDays != event.expectedShipWindowDays ||
            orderByDate != event.extraDataForCatalogSync?.orderByDate ||
            shortDescription != event.extraDataForCatalogSync?.shortDescription ||
            shortDescriptionLocalizableStringId != event.extraDataForCatalogSync?.shortDescriptionLocalizableStringId ||
            minOrderQuantity != event.minOrderQuantity ||
            perStyleMinOrderQuantity != event.perStyleMinOrderQuantity ||
            unitMultiplier != event.unitMultiplier ||
            allowSalesWhenOutOfStock != event.allowSalesWhenOutOfStock ||
            hasImageChanges(event.images) ||
            hasTesterPriceChanges(event.testerPrices)
    }

    private fun hasTesterPriceChanges(eventTesterPrices: List<ProductEvent.TesterPrice>): Boolean {
        if (testerPrices.size != eventTesterPrices.size) {
            return true
        }

        val pricesByGeoKey = testerPrices.associateBy { it.geoKey }
        return eventTesterPrices.any { eventPrice ->
            val dbPrice = pricesByGeoKey[PricingGeoKey.of(eventPrice.country, eventPrice.countryGroup)]
            dbPrice == null || dbPrice.hasRelevantChanges(eventPrice)
        }
    }

    private fun hasImageChanges(eventImages: List<Image>): Boolean {
        // First check if the set of image tokens has changed (additions/removals)
        val currentImageTokens = images.mapNotNullToSet { it.token }
        val eventImageTokens = eventImages.mapNotNullToSet { it.token?.toToken<TokenType.IMAGE>() }
        if (currentImageTokens != eventImageTokens) {
            return true
        }

        // Then check if any existing images have changed content
        val imagesByToken = images.associateBy { it.token }
        return eventImages.any { eventImage ->
            val token = eventImage.token?.toToken<TokenType.IMAGE>()
            val dbImage = token?.let { imagesByToken[it] }
            dbImage != null && dbImage.hasRelevantChanges(eventImage)
        }
    }

    @YawnEntity
    @Entity
    @Table(name = "products_localized_data")
    internal class DbLocalizedData :
        DbReplicatedEntity<ProductLocalizedDataEvent>,
        DbCompositeKeyEntity<DbLocalizedData.DbLocalizedDataId, DbLocalizedData>,
        DbBaseLocalizedData(),
        Serializable {
        @Embeddable
        data class DbLocalizedDataId(
            @Column(updatable = false, nullable = false)
            var localeId: LocaleKey,

            @Column(name = "product_token", nullable = false)
            var productToken: Token<PRODUCT>,
        ) : CompositeId<DbLocalizedData> {
            override val id: Id<DbLocalizedData>
                get() = Id.of(0)
        }

        @EmbeddedId
        override lateinit var cid: DbLocalizedDataId
            protected set

        @Column
        @Version
        override var version: Long = 0

        @Column
        override var sourceVersion: Long = 0

        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn(name = "product_token", referencedColumnName = "token", insertable = false, updatable = false)
        lateinit var product: DbProduct

        @Column
        lateinit var name: String
            protected set

        @Column
        var description: String? = null
            protected set

        override var country: Country?
            get() = cid.localeId.country
            set(value) {}

        override var language: Language
            get() = cid.localeId.language
            set(value) {}

        override val localeKey: LocaleKey
            get() = cid.localeId

        override fun sync(event: ProductLocalizedDataEvent) {
            sourceVersion = event.version
            name = event.nameTranslation.text
            description = event.descriptionTranslation?.text
        }

        override fun initialize(session: WriteSession, event: ProductLocalizedDataEvent) {
            cid = DbLocalizedDataId(
                localeId = event.localeKey,
                productToken = event.parentToken,
            )
        }
    }

    companion object {
        const val WIRE_CACHE_NAME = "wire-cache:layout:layout-products"

        private val WIRE_CACHE_LEVELS = setOf(
            WireCache.Companion.CacheLevel.Redis,
            WireCache.Companion.CacheLevel.Dynamo,
            WireCache.Companion.CacheLevel.Rds,
        )

        val WIRE_CACHE_CONFIG = WireCacheConfig(
            name = WIRE_CACHE_NAME,
            size = 500_000L,
            dynamoTable = "layout_wire_cache_layout_products",
            dynamoAverageTTL = Duration.ofDays(150),
            levels = WIRE_CACHE_LEVELS,
            isLocalizable = false,
        )

        fun WireCache.getProductsByTokens(productTokens: Iterable<Token<PRODUCT>>): Map<Token<PRODUCT>, LayoutProduct> {
            val productTokenStrings = productTokens.map { it.id }
            return getEntitiesBatchedString(
                WIRE_CACHE_NAME,
                DbProduct::class.java,
                LayoutProduct.ADAPTER,
                productTokenStrings,
            ).mapKeys { it.key.toToken() }
        }

        fun WireCache.getProduct(productToken: Token<PRODUCT>): LayoutProduct {
            return getEntity(
                WIRE_CACHE_NAME,
                DbProduct::class.java,
                LayoutProduct.ADAPTER,
                productToken.id,
            )
        }

        fun WireCache.getProduct(productToken: String): LayoutProduct {
            return getEntity(
                WIRE_CACHE_NAME,
                DbProduct::class.java,
                LayoutProduct.ADAPTER,
                productToken,
            )
        }
    }
}
