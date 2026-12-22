package com.faire.catalogs.persistence.entities

import com.faire.api.ApiException.Companion.badRequest
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionAvailableInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationOnHandInventoryUnit
import com.faire.catalogs.persistence.entities.DbCatalogEventSubscriptionsMetrics
import com.faire.catalogs.persistence.entities.DbCatalogPhysicalMeasurements
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionGmv
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionInventorySignals
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionOrderabilityData
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPrice
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPurchasabilityTracking
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionStatesData
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionVariation
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntry
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntryValue
import com.faire.catalogs.persistence.entities.asProductImageCandidates
import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage
import com.faire.catalogs.persistence.search.RecomputeBrandProductSearchIndexOnUpdate
import com.faire.catalogs.persistence.tax.entities.DbProductOptionAvalaraTaxCode
import com.faire.catalogs.product_change_history.api.ProductChangeHistoryLoggedEntity
import com.faire.catalogs.product_listing_quality.api.DbListingQualityProductOption
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.VariationFields
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.nullIfBlank
import com.faire.common.nullIfEmpty
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.WireCacheConfig
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.isNotEmpty
import com.faire.entity_version.child_entity.ExecuteParentUpdateOutOfBand
import com.faire.images.ProductImageViews
import com.faire.localization.DynamoLocalizableWriter
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizationKeyIndex
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.persistence.accessReplicatedAsNotNull
import com.faire.product.DbEntityWithProductOptionToken
import com.faire.product.DbEntityWithProductToken
import com.faire.product.EntryName
import com.faire.product.GlobalTradeItemNumber
import com.faire.product.ProductLocalizationKeyIndex
import com.faire.product.ProductOptionDatabaseConstraints.DEFAULT_PRODUCT_OPTION_NAME
import com.faire.product.ProductOptionDatabaseConstraints.GTIN_MAX_LENGTH
import com.faire.product.ProductOptionDatabaseConstraints.TARIFF_CODE_MAX_LENGTH
import com.faire.product.ProductOptionDatabaseConstraints.VARIATION_FIELDS_BY_LOCALE_SEPARATOR
import com.faire.product.ProductOptionDatabaseConstraints.VARIATION_SEPARATOR
import com.faire.products.inventory.OptionInventoryKey
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariationType.SIZE
import com.faire.proto.geo.PriceGeoConstraint
import com.faire.proto.measurements.Measurements
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.yawn.YawnEntity
import com.squareup.wire.ProtoAdapter
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.BatchSize
import org.jetbrains.annotations.VisibleForTesting
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import java.time.Duration
import javax.persistence.Column
import javax.persistence.Embedded
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.JoinTable
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version
import com.faire.images.ProductImageOrderingAndSelection as ProductImages
import com.faire.proto.data.ProductVariation as ProductVariationProto

private const val BRAND_CODE_MAX_LENGTH = 191

@YawnEntity
@TagProductArea(ProductArea.PRODUCTS)
@BatchSize(size = 100)
@Entity
@Table(name = "product_options")
@ExecuteParentUpdateOutOfBand
@LoggedEntity
@ProductChangeHistoryLoggedEntity
class DbCatalogProductOption :
    DbTimestampedEntity,
    DbExposedEntity<PRODUCT_OPTION>,
    DbListingQualityProductOption,
    DbEntityWithProductToken,
    DbEntityWithProductOptionToken,
    DbDisplayableEntity<DbImageEntity>,
    DynamoLocalizableWireable<ProductOption>,
    DynamoLocalizableWriter,
    SerializableForHibernateBugHHH7668,
    PublishableEntity<ProductOptionEvent> {
    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbCatalogProductOption>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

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

    override fun rootEntityToken(): Token<*> = productToken

    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.CORE_DATA)
    @javax.persistence.Id
    override lateinit var token: Token<PRODUCT_OPTION>
        protected set

    @Column(nullable = false, insertable = true, updatable = false)
    override lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(insertable = true, updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    override val associatedProductToken: Token<PRODUCT>
        get() = productToken

    override val associatedProductOptionToken: Token<PRODUCT_OPTION>
        get() = token

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "productToken", referencedColumnName = "token", insertable = false, updatable = false)
    var product: DbCatalogProduct? = null

    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.CORE_DATA)
    @Column(nullable = false)
    private var name: String = ""

    fun getUntranslatedName(): String = name

    @Deprecated(
        "Reads legacy CRDB translations. Wire the option through " +
            "com.faire.core.cache.DynamoLocalizableWireAdapter.Factory and read displayName instead; use this " +
            "only as the `?:` fallback after that. The class KDoc on " +
            "com.faire.core.localization.DynamoLocalizedFieldFetcher lists the Dynamo read paths.",
    )
    fun getNameForLocale(localeKey: LocaleKey): String? {
        val variations = getOrderedVariations()
        if (variations.isEmpty()) {
            return null
        }
        return variations.joinToString(separator = VARIATION_SEPARATOR) { dbProductVariation ->
            val localizedData = dbProductVariation.productVariationMapEntryValue?.getDataForLocale(localeKey)
            localizedData?.valueTranslation?.text ?: dbProductVariation.value
        }
    }

    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.CORE_DATA)
    @Column(length = BRAND_CODE_MAX_LENGTH)
    var brandCode: String? = null
        set(value) {
            field = value?.trim { it <= ' ' }?.take(BRAND_CODE_MAX_LENGTH)
        }

    @Column(length = GTIN_MAX_LENGTH)
    var globalTradeItemNumber: GlobalTradeItemNumber? = null

    @Column(length = BRAND_CODE_MAX_LENGTH)
    var idempotenceToken: String? = null
        protected set

    @Column(nullable = false)
    var hasTesters = false

    @OneToOne(fetch = FetchType.LAZY, optional = false, orphanRemoval = true)
    @JoinColumn
    lateinit var physicalMeasurements: DbCatalogPhysicalMeasurements
        protected set

    @OneToOne(fetch = FetchType.LAZY, optional = true, orphanRemoval = true)
    @JoinColumn
    var caseMeasurements: DbCatalogPhysicalMeasurements? = null
        protected set

    @Column(length = TARIFF_CODE_MAX_LENGTH)
    var tariffCode: String? = null

    @Column
    var predictedTariffCode: String? = null

    /** Returns the manually entered tariff code if available, or the predicted one if not.  */
    val bestTariffCode: String?
        get() = tariffCode?.nullIfEmpty() ?: predictedTariffCode

    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.CORE_DATA, UpdateScope.INVENTORY_UNITS)
    @Embedded
    var states: DbCatalogProductOptionStatesData = DbCatalogProductOptionStatesData()

    // Delegate lifecycleState to states for DbListingQualityProductOption interface
    override val lifecycleState: Product.LifecycleState
        get() = states.lifecycleState

    // Only used for criteria joins; a list because Hibernate ignores LAZY on a @OneToOne that references a
    // non-primary-key column.
    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_option_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    private var productOptionCombinedAvailableUnits: MutableList<DbCatalogsProductOptionAvailableInventoryUnit> =
        mutableListOf()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_option_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    private var criteriaJoinUseOnlyLocationOnHandUnits:
        MutableList<DbCatalogsProductOptionLocationOnHandInventoryUnit> = mutableListOf()

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "token",
        referencedColumnName = "productOptionToken",
        insertable = false,
        updatable = false,
        nullable = true,
    )
    var productOptionAvalaraTaxCode: DbProductOptionAvalaraTaxCode? = null
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "token",
        referencedColumnName = "product_option_token",
        insertable = false,
        updatable = false,
    )
    var inventorySignals: DbCatalogProductOptionInventorySignals? = null
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var brandAvailability: Product.BrandAvailability = Product.BrandAvailability.IN_STOCK
        protected set

    fun setAvailability(isAvailable: Boolean) {
        this.brandAvailability = if (isAvailable) {
            Product.BrandAvailability.IN_STOCK
        } else {
            Product.BrandAvailability.OUT_OF_STOCK
        }
    }

    @delegate:Transient
    val inventoryKey: OptionInventoryKey by lazy(LazyThreadSafetyMode.NONE) {
        OptionInventoryKey(productToken, token)
    }

    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.CORE_DATA)
    @Embedded
    var orderability: DbCatalogProductOptionOrderabilityData = DbCatalogProductOptionOrderabilityData()
        protected set

    @Column
    var stopSellingAt: DateTime? = null

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productOption", orphanRemoval = true)
    var pricesIncludingDeleted = mutableListOf<DbCatalogProductOptionPrice>()
        protected set

    val prices: List<DbCatalogProductOptionPrice>
        get() = pricesIncludingDeleted.filter { !it.deleted }

    fun findPrice(
        priceGeoConstraint: PriceGeoConstraint,
        includeDeleted: Boolean,
    ): DbCatalogProductOptionPrice? {
        return (if (includeDeleted) pricesIncludingDeleted else prices)
            .firstOrNull { it.priceGeoConstraint == priceGeoConstraint }
    }

    fun deleteAllPrices(session: WriteSession) {
        for (price in prices) {
            price.deleted = true
            session.update(price)
        }
    }

    fun deletePrice(session: WriteSession, priceGeoConstraint: PriceGeoConstraint) {
        val dbExistingPrice = findPrice(priceGeoConstraint = priceGeoConstraint, includeDeleted = true)
            ?: return
        dbExistingPrice.deleted = true
        session.update(dbExistingPrice)
    }

    fun addOrUpdatePrice(
        session: WriteSession,
        priceGeoConstraint: PriceGeoConstraint,
        wholesalePriceMinor: Long,
        retailPriceMinor: Long,
        currency: CurrencyUnit,
        dbPriceFactory: DbCatalogProductOptionPrice.Factory,
    ): DbCatalogProductOptionPrice {
        val dbExistingPrice = findPrice(priceGeoConstraint = priceGeoConstraint, includeDeleted = true)

        return if (dbExistingPrice != null) {
            dbExistingPrice.updateAndActivate(
                wholesalePriceMinor = wholesalePriceMinor,
                retailPriceMinor = retailPriceMinor,
                currency = currency,
            )
            session.update(dbExistingPrice)
        } else {
            val dbNewPrice = dbPriceFactory.create(
                session = session,
                dbProductOption = this,
                priceGeoConstraint = priceGeoConstraint,
                wholesalePriceMinor = wholesalePriceMinor,
                retailPriceMinor = retailPriceMinor,
                currency = currency,
            )
            pricesIncludingDeleted.add(dbNewPrice)

            dbNewPrice
        }
    }

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "token", insertable = false, updatable = false)
    lateinit var catalogsEventSubscriptionsMetric: DbCatalogEventSubscriptionsMetrics
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "token",
        referencedColumnName = "productOptionToken",
        insertable = false,
        updatable = false,
    )
    var productOptionPurchasabilityTracking: DbCatalogProductOptionPurchasabilityTracking? = null
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "token",
        referencedColumnName = "productOptionToken",
        insertable = false,
        updatable = false,
    )
    var productOptionGmv: DbCatalogProductOptionGmv? = null
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "product_option_image_joins",
        joinColumns = [JoinColumn(name = "product_option_token", referencedColumnName = "token")],
        inverseJoinColumns = [JoinColumn(name = "image_token", referencedColumnName = "token")],
    )
    override var images = mutableSetOf<DbCatalogImage>()
        protected set

    override fun setImages(images: Collection<DbImageEntity>): DbCatalogProductOption {
        this.images = images.asSequence().map { it as DbCatalogImage }.toMutableSet()
        return this
    }

    fun getBestImageToDisplay(): DbCatalogImage? {
        return ProductImages.selectImage(
            candidates = images.asProductImageCandidates(ProductImages.Relationship.DIRECT_OPTION) +
                product?.images.orEmpty().asProductImageCandidates(ProductImages.Relationship.PARENT_PRODUCT),
            selection = ProductImages.Selection.OPTION_DISPLAY,
            imageView = ProductImageViews.dbImageEntity,
        )
    }

    override fun parentEntities(): List<DbEntity> = listOfNotNull(product)

    /**
     * Creates a case measurements for this particular [DbProductOption] and returns the created case measurements
     *
     * Implementation may have logic to not create case measurements when some criteria are not fulfilled
     */
    fun createCaseMeasurements(
        session: WriteSession,
        physicalMeasurementsFactory: DbCatalogPhysicalMeasurements.Factory,
        measurements: Measurements?,
    ) {
        check(this.caseMeasurements == null) { "Cannot recreate case measurements for product option" }

        if (measurements != null) {
            val createdCaseMeasurements = if (measurements.isNotEmpty()) {
                physicalMeasurementsFactory.create(session, measurements)
            } else {
                null
            }
            this.caseMeasurements = createdCaseMeasurements
        }
    }

    /**
     * Do not access this field directly! use [getOrderedVariations]
     */
    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productOption", orphanRemoval = true)
    val variations = mutableListOf<DbCatalogProductOptionVariation>()

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "productToken",
        referencedColumnName = "productToken",
        nullable = true,
        insertable = false,
        updatable = false,
    )
    private var variationMap: DbCatalogProductVariationMap? = null

    private constructor(
        dbProduct: DbCatalogProduct,
        productOption: BrandProductOptionUpdate,
        physicalMeasurements: DbCatalogPhysicalMeasurements,
    ) : super() {
        id = Id.generate()
        idempotenceToken = productOption.idempotenceToken
        token = Token.generate()
        brandToken = dbProduct.brandToken
        productToken = dbProduct.token
        product = dbProduct
        hasTesters = dbProduct.testerPriceCents != null
        tariffCode = productOption.tariffCode?.nullIfBlank()
        predictedTariffCode = dbProduct.getNonDeletedOptions().firstNotNullOfOrNull { it.predictedTariffCode }
        this.physicalMeasurements = physicalMeasurements
        variationMap = dbProduct.variationMap
        // TODO (Raf): fix it so we aren't forced to create options as unpublished
        states.unPublish()
    }

    fun getOrderedVariations(): List<DbCatalogProductOptionVariation> {
        val variationOrder = variationMap?.toVariationOrderMap() ?: return listOf()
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

    fun isDefaultOption(): Boolean = variations.isEmpty()

    @VisibleForTesting
    @Deprecated(
        "Reads legacy CRDB variation translations. Wire the option through " +
            "com.faire.core.cache.DynamoLocalizableWireAdapter.Factory instead. The class KDoc on " +
            "com.faire.core.localization.DynamoLocalizedFieldFetcher lists the Dynamo read paths.",
    )
    fun getVariationFieldsByLocale(): Map<LocaleKey, VariationFields> {
        val dbVariations = getOrderedVariations()
        if (dbVariations.isEmpty()) return mapOf()

        val styleVariations = dbVariations.filterNot { it.type == SIZE }.sortedBy { it.name }
        val sizeVariation = dbVariations.firstOrNull { it.type == SIZE }

        // All variations should be translated into the same locales
        val localeKeys = dbVariations.first().productVariationMapEntryValue?.localizedData?.map { it.localeKey }

        return localeKeys?.associateWith { localeKey ->
            VariationFields(
                styleName = styleVariations.joinToString(VARIATION_FIELDS_BY_LOCALE_SEPARATOR) { dbVariation ->
                    dbVariation.productVariationMapEntryValue
                        ?.getDataForLocale(localeKey)
                        ?.valueTranslation
                        ?.text
                        ?: dbVariation.value
                },
                styleGroupName = sizeVariation?.productVariationMapEntryValue
                    ?.getDataForLocale(localeKey)
                    ?.valueTranslation
                    ?.text
                    ?: sizeVariation?.value
                    ?: "",
            )
        } ?: mapOf()
    }

    private fun setNameFromVariations() {
        name = getNameFromVariations().take(191)
        // backwards compatibility
        // FE should move to using [displayName] on the proto
        if (name.isBlank()) {
            name = DEFAULT_PRODUCT_OPTION_NAME
        }
    }

    fun getSizeIndex(): Int? {
        val dbVariations = getOrderedVariations()
        val sizeVariation = dbVariations.firstOrNull { it.type == SIZE }
        return sizeVariation?.productVariationMapEntryValue?.orderIndex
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
            //   We added a ProductOptionProductDataFilter WireFilter as a band-aid, remove that filter
            //   after fixing this.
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
            is ProductLocalizationKeyIndex -> DbCatalogProductOption.localizeWithIndex(
                proto = proto,
                adapter = adapter,
                index = index,
                dbOption = { this },
            )
            else -> localize(proto, adapter)
        }
    }

    fun getWiredSortedImages(wireAdapter: WireAdapter): List<Image> {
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
    fun getWiredBestImage(wireAdapter: WireAdapter): Image? {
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

    override fun getEvent(wireAdapter: WireAdapter): ProductOptionEvent {
        val sortedImages = getWiredSortedImages(wireAdapter)
        val orderedVariations = getOrderedVariations().map {
            ProductOptionEvent.ProductVariation(
                name = it.name,
                value = it.value,
                type = it.type,
                nameLocalizableStringId = it.nameLocalizableStringId,
                valueLocalizableStringId = it.valueLocalizableStringId,
            )
        }
        val deletedPrices = pricesIncludingDeleted.asSequence()
            .filter { it.deleted }
            .map { wireAdapter.toWire(it) }
            .toList()
        return ProductOptionEvent(
            token = token,
            version = version,
            lifecycleState = states.lifecycleState,
            state = states.state,
            productToken = productToken,
            brandToken = brandToken,
            brandCode = brandCode,
            globalTradeItemNumber = globalTradeItemNumber,
            wholesalePriceCents = -1, // -1 until the nullability of the event is deployed in Search
            retailPriceCents = -1, // -1 until the nullability of the event is deployed in Search
            prices = prices.map { wireAdapter.toWire(it) },
            orderabilityType = orderability.orderabilityType,
            expectedShipDate = orderability.expectedShipDate,
            expectedShipWindowDays = orderability.expectedShipWindowDays,
            bestImage = getWiredProductOptionBestImage(wireAdapter),
            variationFieldsByLocale = getVariationFieldsByLocale(),
            hasTesters = hasTesters,
            soldInPrePacks = orderability.soldInPrePacks,
            tariffCode = tariffCode,
            predictedTariffCode = predictedTariffCode,
            name = getUntranslatedName(),
            sizeIndex = getSizeIndex(),
            images = sortedImages,
            productVariations = orderedVariations,
            deletedPrices = deletedPrices,
            brandAvailability = brandAvailability,
            caseMeasurements = caseMeasurements?.let { wireAdapter.toWire(it) },
            physicalMeasurements = wireAdapter.toWire(physicalMeasurements),
            extraDataForCatalogSync = ProductOptionEvent.ExtraDataForCatalogSync(
                idempotenceToken = idempotenceToken,
                // todo(felipe.oliveira): remove this field after the PR that stops reading it is deployed
                //  across all services.
                caseMeasurements = caseMeasurements?.let { wireAdapter.toWire(it) },
                physicalMeasurements = wireAdapter.toWire(physicalMeasurements),
                backorderedUntilDate = states.backorderedUntilDate,
                brandAvailability = brandAvailability,
                testerPriceCents = product?.testerPriceCents,
                stopSellingAt = stopSellingAt,
                createdAt = createdAt,
            ),
        )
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
            dbOption: () -> DbCatalogProductOption?,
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
            protoVariation: ProductVariationProto,
            adapter: WireAdapter,
            index: ProductLocalizationKeyIndex,
            dbVariation: () -> DbCatalogProductOptionVariation?,
        ): ProductVariationProto {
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

        private fun localizeVariation(
            dbVariation: DbCatalogProductOptionVariation,
            protoVariation: ProductVariationProto,
            adapter: WireAdapter,
        ): ProductVariationProto {
            val entry = dbVariation.productVariationMapEntry ?: return protoVariation
            val entryValue = dbVariation.productVariationMapEntryValue ?: return protoVariation
            // Dynamo (user locale) → Hibernate (user locale) → proto's existing value, mirroring the
            // sibling-fallback chain used for the product's own name/description.
            val entryLocalizedData by lazy { adapter.getDataForLocale(entry) }
            val entryValueLocalizedData by lazy { adapter.getDataForLocale(entryValue) }
            return protoVariation.copy(
                name = adapter.localize(entry, DbCatalogProductVariationMapEntry::name)
                    ?.ifEmpty { null }
                    ?: entryLocalizedData?.nameTranslation?.text
                    ?: protoVariation.name,
                value_ = adapter.localize(entryValue, DbCatalogProductVariationMapEntryValue::value)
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
            dynamoTable = "catalogs_wire_cache_product_options",
            dynamoAverageTTL = Duration.ofDays(150),
            levels = WIRE_CACHE_LEVELS,
            isDynamoLocalizable = true,
        )

        fun WireCache.getProductOptionsByTokens(
            localeKey: LocaleKey,
            productOptionTokens: Iterable<Token<PRODUCT_OPTION>>,
        ): Map<Token<PRODUCT_OPTION>, ProductOption> {
            return getEntitiesBatchedToken(
                localeKey = localeKey,
                cacheName = WIRE_CACHE_NAME,
                entityClass = DbCatalogProductOption::class.java,
                adapter = ProductOption.ADAPTER,
                cacheKeys = productOptionTokens,
            )
        }

        fun WireCache.getProductOptionsByTokensIfPresent(
            localeKey: LocaleKey,
            productOptionTokens: Iterable<Token<PRODUCT_OPTION>>,
        ): Map<Token<PRODUCT_OPTION>, ProductOption> {
            return getEntitiesBatchedToken(
                localeKey = localeKey,
                cacheName = WIRE_CACHE_NAME,
                entityClass = DbCatalogProductOption::class.java,
                adapter = ProductOption.ADAPTER,
                cacheKeys = productOptionTokens,
                useBestEffortLookup = true,
            )
        }
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val dbProductVariationFactory: DbCatalogProductOptionVariation.Factory,
        private val dbPhysicalMeasurementsFactory: DbCatalogPhysicalMeasurements.Factory,
    ) {
        fun create(
            session: WriteSession,
            dbProduct: DbCatalogProduct,
            productOption: BrandProductOptionUpdate,
        ): DbCatalogProductOption {
            val dbProductOption = DbCatalogProductOption(
                dbProduct = dbProduct,
                productOption = productOption,
                physicalMeasurements = dbPhysicalMeasurementsFactory.create(session, productOption.measurements),
            )
            dbProductOption.createCaseMeasurements(
                session = session,
                physicalMeasurementsFactory = dbPhysicalMeasurementsFactory,
                measurements = productOption.caseMeasurements,
            )
            session.save(dbProductOption)
            session.flush()

            setVariations(session, dbProductOption, productOption.variations)

            return dbProductOption
        }

        fun setVariations(
            session: WriteSession,
            dbProductOption: DbCatalogProductOption,
            newVariations: List<ProductVariationProto>,
        ) {
            val variationSet = newVariations.mapToSet { it.name!!.trim() }
            if (variationSet.size < newVariations.size) {
                val duplicateVariationsByName = newVariations.groupBy { it.name!!.trim() }
                    .entries
                    .filter { it.value.size > 1 }
                throw badRequest("Duplicate variations for ${duplicateVariationsByName.joinToString()}!")
            }

            val notFoundVariations = dbProductOption.variations.toMutableList()
            for (variation in newVariations) {
                val dbVariation = notFoundVariations.firstOrNull { it.nameIsEqualToTrimmed(variation.name) }
                if (dbVariation != null) {
                    notFoundVariations.remove(dbVariation)
                    dbVariation.setValueIfNew(
                        session = session,
                        newValue = variation.value_!!,
                        variationMap = dbProductOption.product.accessReplicatedAsNotNull().variationMap,
                    )
                } else {
                    dbProductOption.variations.add(
                        dbProductVariationFactory.create(session, variation, dbProductOption),
                    )
                }
            }

            for (dbVariationToRemove in notFoundVariations) {
                dbVariationToRemove.detach()
                session.update(dbVariationToRemove)
            }

            dbProductOption.variations.removeAll(notFoundVariations)

            dbProductOption.setNameFromVariations()
        }
    }
}
