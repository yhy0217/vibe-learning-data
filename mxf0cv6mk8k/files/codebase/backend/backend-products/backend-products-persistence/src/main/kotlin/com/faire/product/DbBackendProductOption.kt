// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.nullIfEmpty
import com.faire.common.toToken
import com.faire.core.cache.Cacheable
import com.faire.core.cache.DynamoLocalizableWireCache
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.WireCacheConfig
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.entity_version.child_entity.ExecuteParentUpdateOutOfBand
import com.faire.images.DbImage
import com.faire.images.ImageQueries
import com.faire.images.ProductImageViews
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizationKeyIndex
import com.faire.model.DbPhysicalMeasurements
import com.faire.orders.DbOrderProductOption
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.product.ProductOptionDatabaseConstraints.BRAND_CODE_MAX_LENGTH
import com.faire.product.ProductOptionDatabaseConstraints.DEFAULT_PRODUCT_OPTION_NAME
import com.faire.product.ProductOptionDatabaseConstraints.GTIN_MAX_LENGTH
import com.faire.product.ProductOptionDatabaseConstraints.TARIFF_CODE_MAX_LENGTH
import com.faire.product.ProductOptionDatabaseConstraints.VARIATION_SEPARATOR
import com.faire.product.inventory.DbBackendProductOptionInventoryUnit
import com.faire.product.inventory.DbBackendProductOptionLocationAvailableInventoryUnit
import com.faire.product.inventory.DbBackendProductOptionLocationOnHandInventoryUnit
import com.faire.product.inventory.InventoryLocationQueries
import com.faire.products.inventory.OptionInventoryKey
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.BrandAvailability.IN_STOCK
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType.SIZE
import com.faire.proto.geo.PriceGeoConstraint
import com.faire.yawn.YawnEntity
import com.squareup.wire.ProtoAdapter
import org.hibernate.annotations.BatchSize
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import java.time.Duration
import javax.persistence.Column
import javax.persistence.Embedded
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.JoinTable
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version
import com.faire.images.ProductImageOrderingAndSelection as ProductImages

@YawnEntity
@TagProductArea(ProductArea.PRODUCTS)
@BatchSize(size = 100)
@Entity(name = "product_options")
@Table(name = "product_options")
@LoggedEntity
@ExecuteParentUpdateOutOfBand
class DbBackendProductOption internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<PRODUCT_OPTION>,
    DbReplicatedEntity<ProductOptionEvent>,
    DbOrderProductOption,
    DbDisplayableEntity<DbImageEntity>,
    Cacheable<PRODUCT_OPTION, ProductOption>,
    DynamoLocalizableWireable<ProductOption> {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBackendProductOption>

    @Column
    @Version
    override var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    override fun incVersion() {
        version++
    }

    override fun getCacheName(): String = WIRE_CACHE_NAME

    @Transient
    override var isDirty = false
        protected set

    override fun setDirty() {
        isDirty = true
    }

    override fun protoAdapter(): ProtoAdapter<ProductOption> = ProductOption.ADAPTER

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT_OPTION>

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", insertable = false, updatable = false)
    override var product: DbBackendProduct? = null
        protected set

    @Column(name = "product_token", nullable = false, insertable = true, updatable = false)
    override lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(name = "product_id", nullable = true, insertable = true, updatable = true)
    private var productId: Id<DbBackendProduct>? = null

    @Column(name = "brand_token", nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    /**
     * The name of this product option. It is a concatenation of the ordered ProductVariation Values.
     * Ex: Variations = [Size: M, Colour:Red] -> Name = M / Red
     * Use getNameForLocale() for the localized/translated name.
     */
    @Column(nullable = false)
    private var name: String = ""

    override fun getUntranslatedName(): String {
        return name
    }

    @Deprecated(
        "Reads legacy CRDB translations. Wire the option through " +
            "com.faire.core.cache.DynamoLocalizableWireAdapter.Factory and read displayName instead; use this " +
            "only as the `?:` fallback after that. The class KDoc on " +
            "com.faire.core.localization.DynamoLocalizedFieldFetcher lists the Dynamo read paths.",
    )
    override fun getNameForLocale(localeKey: LocaleKey): String? {
        val variations = getOrderedVariations()
        if (variations.isEmpty()) {
            return null
        }
        return variations.joinToString(separator = VARIATION_SEPARATOR) { dbProductVariation ->
            val localizedData = dbProductVariation.productVariationMapEntryValue
                ?.getDataForLocale(localeKey)
            localizedData?.valueTranslation?.text ?: dbProductVariation.value
        }
    }

    @Column(length = BRAND_CODE_MAX_LENGTH)
    override var brandCode: String? = null
        set(value) {
            field = value?.trim { it <= ' ' }?.take(BRAND_CODE_MAX_LENGTH)
        }

    @Column(length = GTIN_MAX_LENGTH)
    var globalTradeItemNumber: GlobalTradeItemNumber? = null
        protected set

    @Column(nullable = false)
    var hasTesters = false
        protected set

    val inventoryKey: OptionInventoryKey
        // This is computed to avoid a join on `product` unless needed.
        get() = OptionInventoryKey(productToken, token)

    @Embedded
    override var orderability: DbBackendProductOptionOrderabilityData = DbBackendProductOptionOrderabilityData()

    // A list because Hibernate ignores LAZY on a @OneToOne that references a non-primary-key column. Only meant for
    // criteria joins; read inventory through the inventory readers instead.
    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_option_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    private var productOptionCombinedAvailableUnits: MutableList<DbBackendProductOptionInventoryUnit> =
        mutableListOf()

    /**
     * Temporary: only for the bulk export inventory-count filter in `BrandCatalogExportQueries`, so bulk export is
     * multi-location aware until the catalogs-side ElasticSearch bulk export is available. Do not use elsewhere; read
     * inventory through `BackendInventoryServiceRouter` instead.
     */
    @Deprecated(
        "Temporary criteria join for multi-location bulk export only; remove once the catalogs ElasticSearch bulk " +
            "export is available",
    )
    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_option_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    private var criteriaJoinUseOnlyLocationOnHandUnits:
        MutableList<DbBackendProductOptionLocationOnHandInventoryUnit> = mutableListOf()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "product_option_images",
        joinColumns = [JoinColumn(name = "product_option_id")],
        inverseJoinColumns = [JoinColumn(name = "image_id")],
    )
    override var images = mutableSetOf<DbImage>()

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn
    override lateinit var physicalMeasurements: DbPhysicalMeasurements
        protected set

    // TODO (FD-155854): Potentially make this @ManyToOne so that the measurements can be shared across product options
    @OneToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn
    override var caseMeasurements: DbPhysicalMeasurements? = null
        protected set

    @Column
    var idempotenceToken: String? = null
        protected set

    /**
     * Do not access this field directly! use getVariations()
     */
    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productOption", orphanRemoval = true)
    private val variations = mutableListOf<DbBackendProductOptionVariation>()

    @Column(length = TARIFF_CODE_MAX_LENGTH)
    override var tariffCode: String? = null

    @Column
    override var predictedTariffCode: String? = null

    /** Returns the manually entered tariff code if available, or the predicted one if not.  */
    override val bestTariffCode: String?
        get() = tariffCode?.nullIfEmpty() ?: predictedTariffCode

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_option_id")
    private var allPrices = mutableListOf<DbBackendProductOptionPrice>()

    val pricesIncludingDeleted: List<DbBackendProductOptionPrice>
        get() = allPrices

    val prices: List<DbBackendProductOptionPrice>
        get() = pricesIncludingDeleted.filter { !it.deleted }

    @Embedded
    override var states: DbBackendProductOptionStatesData = DbBackendProductOptionStatesData()
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var brandAvailability: Product.BrandAvailability = IN_STOCK
        protected set

    @Column
    var stopSellingAt: DateTime? = null
        protected set

    /**
     * Returns the display image for this option, falling back to the parent product when the option has no image.
     */
    fun getBestImageToDisplay(): DbImage? {
        return ProductImages.selectImage(
            candidates = images.asProductImageCandidates(ProductImages.Relationship.DIRECT_OPTION) +
                product?.images.orEmpty().asProductImageCandidates(ProductImages.Relationship.PARENT_PRODUCT),
            selection = ProductImages.Selection.OPTION_DISPLAY,
            imageView = ProductImageViews.dbImageEntity,
        )
    }

    override fun setImages(images: Collection<DbImageEntity>): DbBackendProductOption {
        // do nothing. images on products should not be modified outside of event replication
        // but this method is required by the DbDisplayableEntity interface
        return this
    }

    override fun getOrderedVariations(): List<DbBackendProductOptionVariation> {
        val variationOrder = product?.variationMap?.toVariationOrderMap() ?: return listOf()
        // -1 is a valid case, because of a variation loophole we have in the ExternalAPI
        return variations.sortedBy { variationOrder[EntryName(it.name)] ?: -1 }
    }

    fun getVariationNamesAndValues(): Map<String, String> {
        return getOrderedVariations()
            .associate { it.name.lowercase() to it.value }
    }

    fun getNonSizeVariationNamesAndValues(): Map<String, String> {
        return getOrderedVariations().asSequence()
            .filter { it.type != SIZE }
            .associate { it.name.lowercase() to it.value }
    }

    fun getStyleName(): String? {
        return getOrderedVariations()
            .asSequence()
            .filterNot { it.type == SIZE }
            .sortedBy { it.name }
            .joinToString(", ") { it.value.trim() }
            .nullIfEmpty()
    }

    fun getSizeVariationValue(): String? {
        return getOrderedVariations()
            .firstOrNull { it.type == SIZE }
            ?.value
    }

    fun getDescriptiveVariationName(): String {
        return getOrderedVariations()
            .joinToString(", ") { "${it.name.trim()}: ${it.value.trim()}" }
            .ifBlank { DEFAULT_PRODUCT_OPTION_NAME }
    }

    fun getNameFromVariations(): String {
        return getOrderedVariations().joinToString(separator = VARIATION_SEPARATOR, transform = { it.value })
    }

    fun findPrice(
        priceGeoConstraint: PriceGeoConstraint,
        includeDeleted: Boolean,
    ): DbBackendProductOptionPrice? {
        return (if (includeDeleted) pricesIncludingDeleted else prices)
            .firstOrNull { it.priceGeoConstraint == priceGeoConstraint }
    }

    override fun isDefaultOption(): Boolean {
        return variations.isEmpty()
    }

    override fun initialize(session: WriteSession, event: ProductOptionEvent) {
        this.physicalMeasurements = session.save(DbPhysicalMeasurements(session = session, measurements = null))
    }

    override fun toWire(wireAdapter: WireAdapter): ProductOption {
        val variations = getOrderedVariations().map { wireAdapter.toWire(it) }

        return ProductOption(
            id = id.longValue(),
            token = token.id,
            state = states.state,
            lifecycleState = states.lifecycleState,
            brandAvailability = brandAvailability,
            active = states.isForSale,
            deleted = states.isDeleted,
            idempotenceToken = idempotenceToken,
            brandToken = brandToken.id,
            productToken = productToken.id,
            name = name,
            displayName = if (isDefaultOption()) "" else variations.joinToString(VARIATION_SEPARATOR) { it.value_!! },
            brandCode = brandCode,
            gtin = globalTradeItemNumber?.code,
            hasTesters = hasTesters,
            images = getWiredSortedImages(wireAdapter),
            backorderedUntilDate = states.backorderedUntilDate?.millis,
            measurements = wireAdapter.toWire(physicalMeasurements),
            caseMeasurements = caseMeasurements?.let { wireAdapter.toWire(it) },
            // TODO(FD-274609): This is fundamentally wrong, but also hard to fix.
            //   Using the parent's data to populate the child's proto breaks the WireCache.
            //   We added a ProductOptionProductDataFilter WireFilter as a band-aid, remove that filter after fixing this.
            unitMultiplier = product?.orderability?.unitMultiplier,
            variations = variations,
            prices = prices.map { wireAdapter.toWire(it) },
            testerPriceCents = if (hasTesters) product?.testerPriceCents else null,
            testerPrice = if (hasTesters) product?.testerPriceCents?.let { moneyOf(it, CurrencyUnit.USD) } else null,
            tariffCode = tariffCode,
            predictedTariffCode = predictedTariffCode,
            soldInPrePacks = orderability.soldInPrePacks,
            minOrderQuantity = product?.orderability?.minOrderQuantity?.quantity,
            type = ProductOption.Type.REGULAR,
            unitCountPerCartItem = 1L,
            version = version,
            createdAt = createdAt.millis,
            updatedAt = updatedAt.millis,
            orderabilityType = orderability.orderabilityType,
            expectedShipDate = orderability.expectedShipDate?.millis,
            expectedShipWindowDays = orderability.expectedShipWindowDays?.toLong(),
            stopSellingAt = stopSellingAt?.millis,
        )
    }

    override fun rootEntityToken(): Token<*> = productToken

    override fun localize(proto: ProductOption, adapter: WireAdapter): ProductOption {
        val localizedVariations = getOrderedVariations()
            .zip(proto.variations)
            .map { (dbVariation, protoVariation) ->
                localizeVariation(dbVariation, protoVariation, adapter)
            }
        return proto.copy(
            // only `displayName` is derived (and localized) from the variation values.
            displayName = if (isDefaultOption()) {
                ""
            } else {
                localizedVariations.joinToString(VARIATION_SEPARATOR) { it.value_!! }
            },
            variations = localizedVariations,
        )
    }

    override fun localizeWithIndex(
        proto: ProductOption,
        adapter: WireAdapter,
        index: LocalizationKeyIndex,
    ): ProductOption {
        return when (index) {
            is ProductLocalizationKeyIndex -> DbBackendProductOption.localizeWithIndex(
                proto = proto,
                adapter = adapter,
                index = index,
                dbOption = { this },
            )
            else -> localize(proto, adapter)
        }
    }

    override fun getWiredSortedImages(wireAdapter: WireAdapter): List<Image> {
        return ProductImages.orderImages(
            candidates = images.asProductImageCandidates(ProductImages.Relationship.DIRECT_OPTION),
            ordering = ProductImages.Ordering.PRODUCT_PROTO_IMAGE_LIST,
            imageView = ProductImageViews.dbImageEntity,
        ).map { image -> wireAdapter.toWire(image) }
    }

    /**
     * This function should be used when you are displaying the product option's images.
     * If a product option does not have any images, it will return the parent product's best image.
     */
    override fun getWiredBestImage(wireAdapter: WireAdapter): Image? {
        return getBestImageToDisplay()?.let { wireAdapter.toWire(it) }
    }

    /**
     * This function should be used when you only want the best image from the product option's images.
     * It does not consider the parent product's images.
     */
    fun getWiredProductOptionBestImage(wireAdapter: WireAdapter): Image? {
        return ProductImages.selectImage(
            candidates = images.asProductImageCandidates(ProductImages.Relationship.DIRECT_OPTION),
            selection = ProductImages.Selection.OPTION_LOCAL,
            imageView = ProductImageViews.dbImageEntity,
        )?.let { image -> wireAdapter.toWire(image) }
    }

    override fun sync(event: ProductOptionEvent) {
        token = event.token
        brandToken = event.brandToken
        productToken = event.productToken
        brandCode = event.brandCode
        globalTradeItemNumber = event.globalTradeItemNumber
        hasTesters = event.hasTesters == true
        name = event.name
        tariffCode = event.tariffCode
        predictedTariffCode = event.predictedTariffCode
        brandAvailability = event.brandAvailability

        states.sync(event)
        orderability.sync(event)

        val extraDataForCatalogSync = event.extraDataForCatalogSync ?: return

        idempotenceToken = extraDataForCatalogSync.idempotenceToken
        createdAt = extraDataForCatalogSync.createdAt
        stopSellingAt = extraDataForCatalogSync.stopSellingAt
    }

    override fun syncChildEntities(session: WriteSession, event: ProductOptionEvent) {
        if (productOptionCombinedAvailableUnits.isEmpty()) {
            productOptionCombinedAvailableUnits.add(
                DbBackendProductOptionInventoryUnit.findOrCreateForSynchronization(
                    session = session,
                    brandToken = event.brandToken,
                    productToken = event.productToken,
                    productOptionToken = event.token,
                ),
            )
        }

        // BackendProductOptionEventConsumer replicates the brand's location from catalogs before syncing options,
        // so it exists here unless that catalogs fetch failed. The location row is created only when missing.
        val brandLocation = InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(
            session = session,
            brandToken = event.brandToken,
            managedBy = InventoryLocationManagedBy.BRAND,
        )
        if (brandLocation != null) {
            DbBackendProductOptionLocationAvailableInventoryUnit.findOrCreateForSynchronization(
                session = session,
                brandToken = event.brandToken,
                productToken = event.productToken,
                productOptionToken = event.token,
                inventoryLocationToken = brandLocation.token,
                knownOnHandInventory = null,
                knownCommittedInventory = null,
            )
        }

        if (product == null) {
            // If this fails, it's acceptable. We will retry syncing.
            product = ProductQueries.findByToken(session, productToken)
            productId = product!!.id
        }

        DbBackendProductOptionPrice.syncPrices(
            session = session,
            dbBackendProductOption = this,
            prices = event.prices,
            deletedPrices = event.deletedPrices,
        )

        // Sync the images. We can safely look up images because monolith is also the source of truth for images so if they
        // are in the event, then they must exist in catalogs, which in turn means they exist here.
        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = images,
            createsAndUpdates = event.images,
            getUniqueIdentifierFromInput = { it.token!!.toToken() },
            getUniqueIdentifierFromDbEntity = { it.token },
            createDbEntity = { eventImage -> images.add(ImageQueries.findByToken(session, eventImage.token!!.toToken())) },
            deleteDbEntity = { dbImage -> images.remove(dbImage) },
            updateDbEntity = { _, _ ->
                // keep image
            },
        )

        syncVariations(session, event.productVariations.toSet())

        // todo(felipe.oliveira): read from event.physicalMeasurements and event.caseMeasurements
        //  instead of event.extraDataForCatalogSync after the PR that adds the new fields is deployed across all services.
        val extraDataForCatalogSync = event.extraDataForCatalogSync
        if (extraDataForCatalogSync != null) {
            val measurements = extraDataForCatalogSync.physicalMeasurements
            physicalMeasurements.sync(measurements)

            val caseMeasurements = event.extraDataForCatalogSync?.caseMeasurements
            if (caseMeasurements != null) {
                if (this.caseMeasurements == null) {
                    this.caseMeasurements = session.save(DbPhysicalMeasurements(session = session, measurements = null))
                }
                this.caseMeasurements?.sync(caseMeasurements)
            }
        }

        session.update(this)
    }

    // This is called during the sync process when a price is created from an event.
    internal fun addPriceForSync(dbBackendProductOptionPrice: DbBackendProductOptionPrice) {
        allPrices.add(dbBackendProductOptionPrice)
    }

    private fun syncVariations(
        session: WriteSession,
        eventVariations: Set<ProductOptionEvent.ProductVariation>,
    ) {
        val existingVariations = variations.mapToSet { variation ->
            ProductOptionEvent.ProductVariation(
                variation.name,
                variation.value,
            )
        }
        if (eventVariations == existingVariations) return

        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = variations,
            createsAndUpdates = eventVariations,
            getUniqueIdentifierFromInput = { it },
            getUniqueIdentifierFromDbEntity = { dbVariation ->
                ProductOptionEvent.ProductVariation(
                    dbVariation.name,
                    dbVariation.value,
                )
            },
            createDbEntity = { dbVariation ->
                variations.add(
                    session.save(
                        DbBackendProductOptionVariation.create(session, this, dbVariation.name, dbVariation.value),
                    ),
                )
            },
            updateDbEntity = { _, _ ->
                // do nothing
            },
            deleteDbEntity = { dbVariation ->
                session.delete(dbVariation)
                variations.remove(dbVariation)
            },
            preCreateDbEntities = { session.flush() },
        )

        session.flush()
    }

    override fun parentEntities(): List<DbEntity> {
        return listOfNotNull(product)
    }

    companion object {
        const val WIRE_CACHE_NAME = "wire-cache:product-options"

        /**
         * Localizes [proto]'s variations, and the display name built from them, from the product's [index] by the
         * entry and value each variation joins to.
         */
        fun localizeWithIndex(
            proto: ProductOption,
            adapter: WireAdapter,
            index: ProductLocalizationKeyIndex,
            dbOption: () -> DbBackendProductOption?,
        ): ProductOption {
            // Variation names are unique per option.
            val dbVariationsByName by lazy {
                dbOption()?.getOrderedVariations().orEmpty().associateBy { it.name }
            }
            val localizedVariations = proto.variations.map { protoVariation ->
                localizeVariationWithIndex(
                    protoVariation = protoVariation,
                    adapter = adapter,
                    index = index,
                    dbVariation = { protoVariation.name?.let { dbVariationsByName[it] } },
                )
            }
            return proto.copy(
                // only `displayName` is derived (and localized) from the variation values. An option has wired
                // variations only when it is not a default option.
                displayName = if (proto.variations.isEmpty()) {
                    ""
                } else {
                    localizedVariations.joinToString(VARIATION_SEPARATOR) { it.value_!! }
                },
                variations = localizedVariations,
            )
        }

        /**
         * Resolves the variation through the variation map entry and value it joins to, by name and value. Takes both
         * texts from Dynamo when both resolve, which means the variation joins to an entry and a value. Otherwise falls
         * back to [localizeVariation], which also leaves a variation that does not join unlocalized.
         */
        private fun localizeVariationWithIndex(
            protoVariation: ProductVariation,
            adapter: WireAdapter,
            index: ProductLocalizationKeyIndex,
            dbVariation: () -> DbBackendProductOptionVariation?,
        ): ProductVariation {
            val entryName = protoVariation.name
            val entryValue = protoVariation.value_
            val name = entryName
                ?.let { adapter.localizeFieldByIndex(index, ProductLocalizationKeyIndex.entryName(it)) }
                ?.ifEmpty { null }
            val value = if (entryName != null && entryValue != null) {
                adapter.localizeFieldByIndex(
                    index = index,
                    key = ProductLocalizationKeyIndex.entryValue(entryName = entryName, value = entryValue),
                )
            } else {
                null
            }?.ifEmpty { null }
            if (name != null && value != null) {
                return protoVariation.copy(name = name, value_ = value)
            }
            return dbVariation()?.let { localizeVariation(it, protoVariation, adapter) } ?: protoVariation
        }

        /**
         * A variation carries no localizable text of its own — its name and value resolve through the
         * variation-map entry and entry value it points at.
         */
        private fun localizeVariation(
            dbVariation: DbBackendProductOptionVariation,
            protoVariation: ProductVariation,
            adapter: WireAdapter,
        ): ProductVariation {
            val entryValue = dbVariation.productVariationMapEntryValue ?: return protoVariation
            val entry = entryValue.productVariationMapEntry
            val entryLocalizedData = adapter.getDataForLocale(entry)
            val entryValueLocalizedData = adapter.getDataForLocale(entryValue)
            return protoVariation.copy(
                name = adapter.localize(entry, DbBackendProductVariationMapEntry::name)?.ifEmpty { null }
                    ?: entryLocalizedData?.nameTranslation?.text
                    ?: protoVariation.name,
                value_ = adapter.localize(entryValue, DbBackendProductVariationMapEntryValue::value)
                    ?.ifEmpty { null }
                    ?: entryValueLocalizedData?.valueTranslation?.text
                    ?: protoVariation.value_,
            )
        }

        private val WIRE_CACHE_LEVELS = setOf(
            WireCache.Companion.CacheLevel.Redis,
            WireCache.Companion.CacheLevel.Dynamo,
            WireCache.Companion.CacheLevel.Rds,
        )

        internal val WIRE_CACHE_CONFIG = WireCacheConfig(
            name = WIRE_CACHE_NAME,
            size = 2_500_000L,
            dynamoTable = "wire_cache_product_options",
            dynamoAverageTTL = Duration.ofDays(150),
            levels = WIRE_CACHE_LEVELS,
            isDynamoLocalizable = true,
        )

        fun WireCache.getProductOption(
            productOptionToken: String,
        ): ProductOption {
            return getEntity(
                cacheName = WIRE_CACHE_NAME,
                entityClass = DbBackendProductOption::class.java,
                adapter = ProductOption.ADAPTER,
                cacheKey = productOptionToken,
            )
        }

        fun WireCache.getProductOptions(
            productOptionTokens: Iterable<String>,
        ): Map<String, ProductOption> {
            return getEntitiesBatchedString(
                cacheName = WIRE_CACHE_NAME,
                entityClass = DbBackendProductOption::class.java,
                adapter = ProductOption.ADAPTER,
                cacheKeys = productOptionTokens,
            )
        }

        fun WireCache.getProductOptionsByTokens(
            productOptionTokens: Iterable<Token<PRODUCT_OPTION>>,
        ): Map<Token<PRODUCT_OPTION>, ProductOption> {
            return getEntitiesBatchedToken(
                WIRE_CACHE_NAME,
                DbBackendProductOption::class.java,
                ProductOption.ADAPTER,
                productOptionTokens,
            )
        }

        fun WireCache.getProductOptionsByTokens(
            localeKey: LocaleKey,
            productOptionTokens: Iterable<Token<PRODUCT_OPTION>>,
        ): Map<Token<PRODUCT_OPTION>, ProductOption> {
            return getEntitiesBatchedToken(
                localeKey,
                WIRE_CACHE_NAME,
                DbBackendProductOption::class.java,
                ProductOption.ADAPTER,
                productOptionTokens,
            )
        }

        fun DynamoLocalizableWireCache.getRawProductOptionsByTokens(
            productOptionTokens: Iterable<Token<PRODUCT_OPTION>>,
        ): Map<Token<PRODUCT_OPTION>, ProductOption> {
            return getRawEntitiesBatchedToken(
                cacheName = WIRE_CACHE_NAME,
                entityClass = DbBackendProductOption::class.java,
                adapter = ProductOption.ADAPTER,
                cacheKeys = productOptionTokens,
            )
        }

        fun WireCache.getProductOptionsByTokensIfPresent(
            localeKey: LocaleKey,
            productOptionTokens: Iterable<Token<PRODUCT_OPTION>>,
        ): Map<Token<PRODUCT_OPTION>, ProductOption> {
            return getEntitiesBatchedToken(
                localeKey,
                WIRE_CACHE_NAME,
                DbBackendProductOption::class.java,
                ProductOption.ADAPTER,
                productOptionTokens,
                useBestEffortLookup = true,
            )
        }
    }
}

fun Collection<DbOrderProductOption>.toWired(session: ReadSession, wireAdapter: WireAdapter): List<ProductOption> {
    val dbProductOptions = ProductOptionQueries.findAllByTokens(session, this.map { it.token })
    return wireAdapter.toWire(dbProductOptions)
}
