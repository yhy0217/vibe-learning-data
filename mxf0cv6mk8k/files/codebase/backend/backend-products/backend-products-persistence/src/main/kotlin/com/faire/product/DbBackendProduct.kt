// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.address.Country
import com.faire.brand.BrandReferenceQueries
import com.faire.brand.DbBrandReference
import com.faire.brands.backend_views.DbBrandsBackendProductReplicatedView
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductLocalizedDataEvent
import com.faire.common.Descriptions.MAX_PRODUCT_DESCRIPTION_LENGTH
import com.faire.common.Descriptions.MAX_SHORT_DESCRIPTION_LENGTH
import com.faire.common.Descriptions.truncate
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.cache.Cacheable
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.WireCacheConfig
import com.faire.core.cache.getProtoAdapter
import com.faire.core.cache.refresh.RefreshWireCacheOnUpdate
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ProductCustomizationsV2Converter
import com.faire.core.protos.ShippingWindow
import com.faire.core.protos.completeNonReturnableReason
import com.faire.core.protos.getStyleName
import com.faire.core.protos.isOptionNotForIndividualSale
import com.faire.core.protos.isSize
import com.faire.entity_version.child_entity.ExecuteParentUpdateOutOfBand
import com.faire.images.DbImage
import com.faire.images.ImageQueries
import com.faire.images.ProductImageViews
import com.faire.localization.DbBackendLocalizableEntity
import com.faire.localization.DbBackendTranslation
import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.DbLocalizableEntity
import com.faire.localization.DbLocalizedEntity
import com.faire.localization.IndexedDynamoLocalizable
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.LocalizableStringIdentifierConverter
import com.faire.localization.LocalizationKeyIndex
import com.faire.localization.LocalizationKeyIndexEntries
import com.faire.localization.TranslationSource
import com.faire.orders.DbOrderProduct
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.persistence.castAs
import com.faire.persistence.createYawnCriteria
import com.faire.product.references.DbProductReference
import com.faire.product.references.DbProductReferenceById
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.MerchandisingType.CUSTOM
import com.faire.proto.data.Product.MerchandisingType.REGULAR
import com.faire.proto.data.ProductAttributeValueSource.BRAND_TAG
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.ProductVariationType
import com.faire.taxonomy.DbBackendProductTaxonomyAttributeValue
import com.faire.taxonomy.DbTaxonomyType
import com.faire.taxonomy.DbTaxonomyTypeTable
import com.faire.taxonomy.ProductTaxonomyAttributeValueSourceSelector.Companion.EXCLUSION_SOURCES
import com.faire.yawn.Yawn.Companion.createProjectedDetachedCriteria
import com.faire.yawn.YawnEntity
import com.faire.yawn.YawnTableDef
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.criteria.query.EntityYawnQueryScope
import com.squareup.wire.ProtoAdapter
import org.hibernate.annotations.BatchSize
import org.joda.time.DateTime
import java.time.Duration
import javax.persistence.Column
import javax.persistence.Convert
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
import javax.persistence.OrderBy
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version
import com.faire.images.ProductImageOrderingAndSelection as ProductImages

private val logger = Logger.getLogger(ProductArea.PRODUCTS)

/**
 * DbProduct mutation is moving into catalogs. If non-catalogs code requires mutation, we must use ProductManager.
 *
 * If you have any questions around this entity, please consult #pod-products-infrastructure
 */
@YawnEntity
@TagProductArea(ProductArea.PRODUCTS)
@Suppress("DoNotUseDeprecatedProductArea")
@BatchSize(size = 100)
@Entity(name = "products")
@Table(name = "products")
@LoggedEntity
@ExecuteParentUpdateOutOfBand
@RefreshWireCacheOnUpdate
class DbBackendProduct internal constructor() :
    DbTimestampedEntity(),
    Cacheable<PRODUCT, Product>,
    DbBackendLocalizableEntity<DbBackendProduct.DbLocalizedData>,
    DbReplicatedEntity<ProductEvent>,
    DbDisplayableEntity<DbImageEntity>,
    DbOrderProduct,
    DynamoLocalizableWireable<Product>,
    IndexedDynamoLocalizable,
    DbBrandsBackendProductReplicatedView {

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBackendProduct>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT>
        protected set

    override fun rootEntityToken(): Token<*> = token

    override val localizationKey: String
        get() = ProductLocalizationKeyIndex.PRODUCT_KEY

    /**
     * Indexes the product and the children [localizeWithIndex] reads, plus its taxonomy type and the attributes and
     * constrained values of its attribute values, whose translations live under their own taxonomy roots. Only
     * brand-tagged taxonomy attribute values are indexed, since those are the only ones the product wires.
     */
    override fun buildLocalizationKeyIndex(
        builder: LocalizationKeyIndexEntries.Builder,
    ): LocalizationKeyIndexEntries.Builder {
        val brandTaggedAttributeValues = getTaxonomyAttributeValues(includeDeleted = false)
            .filter { it.source == BRAND_TAG }
        return builder
            .add(this)
            .addAll(variationMap.entries)
            .addAll(getCustomizationsIncludingInactive())
            .addAll(getProductInformation())
            .addAll(brandTaggedAttributeValues)
            .addAll(listOfNotNull(taxonomyType))
            .addAll(brandTaggedAttributeValues.map { it.taxonomyAttribute }.distinctBy { it.token })
            .addAll(brandTaggedAttributeValues.mapNotNull { it.taxonomyAttributeValue })
    }

    // TODO FD-230092: Required for datascience.
    @Column(name = "brand_id", insertable = true, updatable = false)
    private lateinit var brandId: Id<DbBrandReference>

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", insertable = false, updatable = false)
    override lateinit var brand: DbBrandReference
        protected set

    @Column(name = "brand_token")
    override lateinit var brandToken: Token<BRAND>
        protected set

    @Column(name = "custom")
    var isCustom: Boolean = false
        protected set

    @Column(nullable = false, length = 255)
    override lateinit var name: String
        protected set

    @LocalizableStringIdField(
        sourceProperty = "name",
        field = LocalizableField.PRODUCTS__NAME,
    )
    @Convert(converter = LocalizableStringIdentifierConverter::class)
    @Column(nullable = true)
    var nameLocalizableStringId: LocalizableStringIdentifier? = null
        protected set

    @Column
    var machineTranslatedEnglishName: String? = null
        protected set

    @Column
    var shortDescription: String? = null
        protected set

    @LocalizableStringIdField(
        sourceProperty = "shortDescription",
        field = LocalizableField.PRODUCTS__SHORT_DESCRIPTION,
    )
    @Convert(converter = LocalizableStringIdentifierConverter::class)
    @Column(nullable = true)
    var shortDescriptionLocalizableStringId: LocalizableStringIdentifier? = null
        protected set

    @Column(length = MAX_DESCRIPTION_LENGTH)
    override var description: String? = null
        protected set

    @LocalizableStringIdField(
        sourceProperty = "description",
        field = LocalizableField.PRODUCTS__DESCRIPTION,
    )
    @Convert(converter = LocalizableStringIdentifierConverter::class)
    @Column(nullable = true)
    var descriptionLocalizableStringId: LocalizableStringIdentifier? = null
        protected set

    override fun getOriginalLocaleId(): String? {
        return super.getOriginalLocaleId()
    }

    override fun getOriginalLocaleKey(): LocaleKey? {
        return super.getOriginalLocaleKey()
    }

    private fun isE2eTestProduct(): Boolean {
        return brand.name.startsWith("Some Test Brand")
            || brand.name.startsWith("E2E Test")
            || brand.name.startsWith("Test E2E")
    }

    override fun getDataForLocale(localeKey: LocaleKey): DbLocalizedData? {
        // Don't bother translating for E2E products for now.
        return if (isE2eTestProduct()) null else super.getDataForLocale(localeKey)
    }

    override fun getDataForOriginalLocale(): DbLocalizedData? {
        return super.getDataForOriginalLocale()
    }

    @Deprecated(
        "Reads legacy CRDB translations. Fetch the description through " +
            "com.faire.core.localization.DynamoLocalizedFieldFetcher instead and use this only as the `?:` " +
            "fallback after that fetch. See KDoc on DynamoLocalizedFieldFetcher on fetching product translations " +
            "through dynamo.",
    )
    override fun getDescriptionForLocale(localeKey: LocaleKey): String? {
        return (getDataForLocale(localeKey)?.descriptionTranslation?.text ?: description)?.let {
            truncate(it, MAX_PRODUCT_DESCRIPTION_LENGTH)
        }
    }

    override fun getUntranslatedName(): String {
        return name
    }

    fun getUntranslatedDescription(): String? {
        return description
    }

    /**
     * The description's own source locale (the locale of its USER-authored translation), which can differ from
     * [getOriginalLocaleKey] when a brand authored different fields in different languages.
     */
    fun getDescriptionOriginalLocaleKey(): LocaleKey? {
        return localizedData
            .firstOrNull { it.descriptionTranslation?.source == TranslationSource.USER }
            ?.descriptionTranslation
            ?.localeKey
    }

    @Deprecated(
        "Reads legacy CRDB translations. Fetch the name through " +
            "com.faire.core.localization.DynamoLocalizedFieldFetcher instead and use this only as the `?:` " +
            "fallback after that fetch. See KDoc on DynamoLocalizedFieldFetcher on fetching product translations " +
            "through dynamo.",
    )
    override fun getNameForLocale(localeKey: LocaleKey): String {
        return getDataForLocale(localeKey)?.nameTranslation?.text ?: name
    }

    @Column
    var testerPriceCents: Long? = null
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", referencedColumnName = "id")
    private val options = mutableListOf<DbBackendProductOption>()

    override val optionsIncludingDeleted: List<DbBackendProductOption>
        get() = options

    override fun getNonDeletedOptions(): List<DbBackendProductOption> {
        return options.filter { !it.states.isDeleted }
    }

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_token", referencedColumnName = "token")
    @OrderBy("orderIndex ASC")
    private val customizations = mutableListOf<DbBackendProductCustomization>()

    override fun getCustomizationsIncludingInactive(): List<DbBackendProductCustomization> {
        return customizations.toList()
    }

    fun getActiveCustomizations(): List<DbBackendProductCustomization> {
        return customizations.filter { it.active }
    }

    @OneToMany(fetch = FetchType.LAZY, targetEntity = DbBackendBrandProductTagRelation::class)
    @JoinColumn(name = "product_token", referencedColumnName = "token", insertable = false, updatable = false)
    var brandProductTagRelations: List<DbBackendBrandProductTagRelation> = listOf()

    /**
     * This was used for sorting, with products with lower scores ranked higher. It is now deprecated.
     */
    @Column
    @Deprecated(
        message = "newScore hasn't been updated since Aug 2022, use GenericProductTokenRecommender instead",
        replaceWith = ReplaceWith("GenericProductTokenRecommender"),
    )
    var newScore = 0L
        protected set

    @Column(name = "maker_best_seller", nullable = true)
    private var _makerBestSeller: Boolean? = false

    var makerBestSeller: Boolean
        get() = _makerBestSeller ?: false
        set(value) {
            _makerBestSeller = value
        }

    // Fake OneToMany, actually @OneToOne but avoiding N+1 issue
    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_token", referencedColumnName = "token")
    var relativePosition: MutableList<DbProductRelativePosition> = mutableListOf()
        protected set

    // TODO(ryan.orr): clean up and refactor non-returnable logic
    @Column
    @Enumerated(EnumType.STRING)
    override var nonReturnableReason: Product.NonReturnableReason? = null

    /**
     * When set, will prevent the product from having the non-returnable reason.
     * The product may still be non-returnable due to another reason
     */
    @Column
    @Enumerated(EnumType.STRING)
    var ignoredNonReturnableReason: Product.NonReturnableReason? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    override var nonResellableReason: Product.NonResellableReason? = null
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "product_images",
        joinColumns = [JoinColumn(name = "product_id")],
        inverseJoinColumns = [JoinColumn(name = "image_id")],
    )
    override val images = mutableSetOf<DbImage>()

    @Column
    var idempotenceToken: String? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    override var madeInCountry: Country? = null

    @Embedded
    override var orderability: DbBackendProductOrderabilityData = DbBackendProductOrderabilityData()
        protected set

    @OneToMany(fetch = FetchType.LAZY, orphanRemoval = true)
    @JoinColumn(name = "productToken", referencedColumnName = "token")
    private val productVariationMaps = mutableListOf<DbBackendProductVariationMap>()

    override val variationMap: DbBackendProductVariationMap
        get() = productVariationMaps.single()

    // Needed for backward compatibility in case of rollback and for data science.
    // Must be nullable to allow saving the entity during sync from event before the variation map is created, though
    // in practice this will be non-null after each transaction.
    @Column
    var variationMapId: Id<DbBackendProductVariationMap>? = null
        protected set

    /**
     * In order to set/change the value of this field, use ProductTaxonomyTypeUpdater
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    override var taxonomyType: DbTaxonomyType? = null
        protected set(value) {
            field = value
            taxonomyTypeToken = value?.token
        }

    @Column
    override var taxonomyTypeToken: Token<TAXONOMY_TYPE>? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    override var merchandisingType: Product.MerchandisingType = REGULAR
        set(value) {
            field = value
            if (value == CUSTOM) {
                // We need to keep populating 'isCustom' field until DS/Mode Reports migrate
                isCustom = true
            }
        }

    @Embedded
    override var states: DbBackendMutableProductStatesData = DbBackendMutableProductStatesData()
        protected set

    fun isPurchasable(): Boolean = states.isForSale && brand.active

    /**
     * The first time the product was able to be purchased at.
     * This is the same as the first time the product was in LifecycleState.PUBLISHED && State.FOR_SALE
     */
    @Column(nullable = true)
    var firstPurchasableAt: DateTime? = null
        protected set

    @Embedded
    override var brandAvailability: DbBackendProductBrandAvailabilityData = DbBackendProductBrandAvailabilityData()
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id")
    private val productInformation = mutableListOf<DbProductInformation>()
    fun getProductInformation(): List<DbProductInformation> = productInformation.toList()

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "product")
    private val taxonomyAttributeValues = mutableListOf<DbBackendProductTaxonomyAttributeValue>()

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "product")
    override var localizedData: MutableList<DbLocalizedData> = mutableListOf()

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "product")
    val allTesterPrices: MutableList<DbBackendProductTesterPrice> = mutableListOf()

    val testerPrices: List<DbBackendProductTesterPrice>
        get() = allTesterPrices.filter { !it.deleted }

    @YawnEntity
    @TagProductArea(ProductArea.PRODUCTS)
    @Entity(name = "products_localized_data")
    @Table(name = "products_localized_data")
    class DbLocalizedData :
        DbLocalizedEntity(),
        DbReplicatedEntity<ProductLocalizedDataEvent> {
        @javax.persistence.Id
        override lateinit var id: Id<DbLocalizedData>
            protected set

        @Column
        @Version
        override var version: Long = 0

        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var product: DbBackendProduct
            protected set

        @Column(name = "product_id", updatable = false, nullable = false, insertable = false)
        lateinit var productId: Id<DbBackendProduct>
            protected set

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var nameTranslation: DbBackendTranslation
            protected set

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        var descriptionTranslation: DbBackendTranslation? = null
            protected set

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        var shortDescriptionTranslation: DbBackendTranslation? = null
            protected set

        @Column
        override var sourceVersion: Long = 0L

        override fun sync(event: ProductLocalizedDataEvent) {
            if (event.localeKey != this.localeKey) {
                setLocale(event.localeKey)
            }
        }

        override fun syncChildEntities(session: WriteSession, event: ProductLocalizedDataEvent) {
            super.syncChildEntities(session, event)

            if (!this::product.isInitialized) {
                this.product = ProductQueries.findByToken(session, event.parentToken)
            }
            val productId = this.product.id

            if (this::nameTranslation.isInitialized) {
                this.nameTranslation.syncToTranslation(session, event.nameTranslation)
            } else {
                this.nameTranslation = DbBackendTranslation.createForEntity(
                    session = session,
                    localizableEntityKlass = DbBackendProduct::class,
                    localizableEntityId = productId,
                    property = DbLocalizedData::nameTranslation,
                    localeKey = event.localeKey,
                    translation = event.nameTranslation,
                )
            }

            if (event.descriptionTranslation != null) {
                if (this.descriptionTranslation == null) {
                    this.descriptionTranslation = DbBackendTranslation.createForEntity(
                        session = session,
                        localizableEntityKlass = DbBackendProduct::class,
                        localizableEntityId = productId,
                        property = DbLocalizedData::descriptionTranslation,
                        localeKey = event.localeKey,
                        translation = event.descriptionTranslation!!,
                    )
                }

                this.descriptionTranslation?.syncToTranslation(session, event.descriptionTranslation!!)
            }

            if (event.shortDescriptionTranslation != null) {
                if (this.shortDescriptionTranslation == null) {
                    this.shortDescriptionTranslation = DbBackendTranslation.createForEntity(
                        session = session,
                        localizableEntityKlass = DbBackendProduct::class,
                        localizableEntityId = productId,
                        property = DbLocalizedData::shortDescriptionTranslation,
                        localeKey = event.localeKey,
                        translation = event.shortDescriptionTranslation!!,
                    )
                }

                this.shortDescriptionTranslation?.syncToTranslation(session, event.shortDescriptionTranslation!!)
            }
        }

        override fun initialize(session: WriteSession, event: ProductLocalizedDataEvent) {
            id = Id.generate()
        }

        override fun init(parent: DbLocalizableEntity<DbBaseLocalizedData>, localeKey: LocaleKey) {
            this.id = Id.generate()
            super.init(parent, localeKey)
        }
    }

    fun getTaxonomyAttributeValues(includeDeleted: Boolean): List<DbBackendProductTaxonomyAttributeValue> {
        return if (includeDeleted) {
            taxonomyAttributeValues.filter { it.source !in EXCLUSION_SOURCES }
        } else {
            taxonomyAttributeValues.filter { !it.deleted && it.source !in EXCLUSION_SOURCES }
        }.sortedBy { it.taxonomyAttributeValue?.sequence }
    }

    @Transient
    override var isDirty = false
        protected set

    override fun setDirty() {
        isDirty = true
    }

    fun getAllProductAndOptionImages(): Set<DbImage> {
        return images + getNonDeletedOptions().flatMap { it.images }
    }

    override fun setImages(images: Collection<DbImageEntity>): DbBackendProduct {
        // do nothing. images on products should not be modified outside of event replication
        // but this method is required by the DbDisplayableEntity interface
        return this
    }

    override fun incVersion() {
        version += 1
    }

    override fun getCacheName(): String {
        return DbBackendProduct.WIRE_CACHE_NAME
    }

    override fun protoAdapter(): ProtoAdapter<Product> = getProtoAdapter()

    fun getBestImage(): DbImage? {
        return ProductImages.selectImage(
            candidates = images.asProductImageCandidates(ProductImages.Relationship.DIRECT_PRODUCT) +
                options.flatMap { option ->
                    option.images.asProductImageCandidates(ProductImages.Relationship.OPTION_IN_PRODUCT_CONTEXT)
                },
            selection = ProductImages.Selection.LEGACY_COMBINED_PRODUCT_PRIMARY,
            imageView = ProductImageViews.dbImageEntity,
        )
    }

    fun getWiredOptions(wireAdapter: WireAdapter): List<ProductOption> {
        return wireAdapter.toWire(
            getNonDeletedOptions().sortedWith(
                compareBy<DbBackendProductOption> { it.createdAt.millis }
                    .thenBy { it.id },
            ),
        )
    }

    override fun getWiredSortedImages(wireAdapter: WireAdapter): List<Image> {
        return ProductImages.orderImages(
            candidates = images.asProductImageCandidates(ProductImages.Relationship.DIRECT_PRODUCT),
            ordering = ProductImages.Ordering.PRODUCT_PROTO_IMAGE_LIST,
            imageView = ProductImageViews.dbImageEntity,
        ).map { image -> wireAdapter.toWire(image) }
    }

    override fun getWiredBestImage(wireAdapter: WireAdapter): Image? {
        return getBestImage()?.let { wireAdapter.toWire(it) }
    }

    override fun toWire(wireAdapter: WireAdapter): Product {
        val options = getWiredOptions(wireAdapter)
        return toWireImpl(wireAdapter, options)
    }

    /**
     * Children are matched to [proto] by identity rather than list position because a proto wired during
     * create/update lists them in insertion order, while a re-read lists them in database order.
     */
    override fun localize(proto: Product, adapter: WireAdapter): Product {
        // Dynamo (user locale) → Hibernate (user locale) → proto's existing value (raw / English
        // baked at cache-build time). Each `?:` link is a separate translation framework; the
        // adapter exposes them as siblings and this body picks the first hit.
        val dbLocalizedData = adapter.getDataForLocale(this)
        val localizedCustomizations = localizeCustomizations(proto, adapter)
        val localizedProduct = proto.copy(
            name = adapter.localize(this, DbBackendProduct::name)?.ifEmpty { null }
                ?: dbLocalizedData?.nameTranslation?.text
                ?: proto.name,
            // `toWireImpl` already falls back to the description for products with no short
            // description, but only over raw column data — the translated description has to be
            // reached through both frameworks here before the proto's baked-in English wins.
            shortDescription = (
                adapter.localize(this, DbBackendProduct::shortDescription)?.ifEmpty { null }
                    ?: dbLocalizedData?.shortDescriptionTranslation?.text
                    ?: adapter.localize(this, DbBackendProduct::description)?.ifEmpty { null }
                    ?: dbLocalizedData?.descriptionTranslation?.text
                    ?: proto.shortDescription
                )?.let { truncate(it, MAX_SHORT_DESCRIPTION_LENGTH) },
            description = (
                adapter.localize(this, DbBackendProduct::description)?.ifEmpty { null }
                    ?: dbLocalizedData?.descriptionTranslation?.text
                    ?: proto.description
                )?.let { truncate(it, MAX_PRODUCT_DESCRIPTION_LENGTH) },
            variationMap = proto.variationMap?.let { variationMap.localize(it, adapter) },
            productInformation = localizeProductInformation(proto, adapter),
            customizations = localizedCustomizations,
            customizationsV2 = ProductCustomizationsV2Converter.toV2(localizedCustomizations),
            attributeValues = localizeAttributeValues(proto = proto, adapter = adapter, index = null),
            options = localizeOptions(proto, adapter),
            taxonomyType = proto.taxonomyType?.let { protoType ->
                taxonomyType?.let { adapter.toWire(it) } ?: protoType
            },
        ).run {
            copy(
                styleGroups = getStyleGroups(this),
            )
        }
        return localizedProduct.completeNonReturnableReason(
            stringTranslator = adapter.getStringTranslator(),
            nonReturnableReason = nonReturnableReason,
        )
    }

    /**
     * Localizes the product's own fields, and each child type localizes itself, from the product's
     * [ProductLocalizationKeyIndex] by the values on the raw [proto], loading entities only for the CRDB fallback.
     * Taxonomy types are rooted outside the product, so they are wired through [adapter] rather than the index. Attribute
     * values resolve their str value from the index, but still load their entities for the attribute and value names.
     */
    override fun localizeWithIndex(proto: Product, adapter: WireAdapter, index: LocalizationKeyIndex): Product {
        return when (index) {
            is ProductLocalizationKeyIndex -> localizeWithProductIndex(proto, adapter, index)
            else -> localize(proto, adapter)
        }
    }

    private fun localizeWithProductIndex(
        proto: Product,
        adapter: WireAdapter,
        index: ProductLocalizationKeyIndex,
    ): Product {
        val dbLocalizedData by lazy { adapter.getDataForLocale(this) }
        val dbInformationByFieldName by lazy { getProductInformation().associateBy { it.fieldName } }
        val dbCustomizationsByToken by lazy { getCustomizationsIncludingInactive().associateBy { it.token.id } }
        val dbOptionsByToken by lazy { getNonDeletedOptions().associateBy { it.token.id } }
        val localizedCustomizations = proto.customizations.map { protoCustomization ->
            DbBackendProductCustomization.localizeWithIndex(
                proto = protoCustomization,
                adapter = adapter,
                index = index,
                dbCustomization = { protoCustomization.token?.let { dbCustomizationsByToken[it] } },
            )
        }
        val localizedProduct = proto.copy(
            name = adapter.localizeFieldByIndex(index, ProductLocalizationKeyIndex.name)?.ifEmpty { null }
                ?: dbLocalizedData?.nameTranslation?.text
                ?: proto.name,
            // A product without a short description shows its description truncated, so its short description is
            // looked up only when it has one. The proto's short description already falls back to the description.
            shortDescription = this.shortDescription?.let {
                adapter.localizeFieldByIndex(index, ProductLocalizationKeyIndex.shortDescription)?.ifEmpty { null }
                    ?: dbLocalizedData?.shortDescriptionTranslation?.text
            }
                ?: adapter.localizeFieldByIndex(index, ProductLocalizationKeyIndex.description)?.ifEmpty { null }
                    ?.let { truncate(it, MAX_SHORT_DESCRIPTION_LENGTH) }
                ?: dbLocalizedData?.descriptionTranslation?.text?.let { truncate(it, MAX_SHORT_DESCRIPTION_LENGTH) }
                ?: proto.shortDescription
                ?: proto.description?.let { truncate(it, MAX_SHORT_DESCRIPTION_LENGTH) },
            description = (
                adapter.localizeFieldByIndex(index, ProductLocalizationKeyIndex.description)?.ifEmpty { null }
                    ?: dbLocalizedData?.descriptionTranslation?.text
                    ?: proto.description
                )?.let { truncate(it, MAX_PRODUCT_DESCRIPTION_LENGTH) },
            variationMap = proto.variationMap?.let { protoVariationMap ->
                DbBackendProductVariationMap.localizeWithIndex(
                    proto = protoVariationMap,
                    adapter = adapter,
                    index = index,
                    dbVariationMap = { this.variationMap },
                )
            },
            productInformation = proto.productInformation.map { protoInformation ->
                DbProductInformation.localizeWithIndex(
                    proto = protoInformation,
                    adapter = adapter,
                    index = index,
                    dbInformation = { protoInformation.fieldName?.let { dbInformationByFieldName[it] } },
                )
            },
            customizations = localizedCustomizations,
            customizationsV2 = ProductCustomizationsV2Converter.toV2(localizedCustomizations),
            attributeValues = localizeAttributeValues(proto = proto, adapter = adapter, index = index),
            options = proto.options.map { protoOption ->
                DbBackendProductOption.localizeWithIndex(
                    proto = protoOption,
                    adapter = adapter,
                    index = index,
                    dbOption = { protoOption.token?.let { dbOptionsByToken[it] } },
                )
            },
            taxonomyType = proto.taxonomyType?.let { protoType ->
                taxonomyType?.let { adapter.toWire(it) } ?: protoType
            },
        ).run {
            copy(
                styleGroups = getStyleGroups(
                    partialProduct = this,
                    untranslatedSizeValueByOptionToken = {
                        proto.options.associate { option ->
                            option.token to option.variations.singleOrNull { it.isSize() }?.value_
                        }
                    },
                    // The raw proto's size entry lists the raw values, in the entity's order.
                    sizeEntryValues = {
                        proto.variationMap?.entries?.singleOrNull { it.type == ProductVariationType.SIZE }?.values
                    },
                ),
            )
        }
        return localizedProduct.completeNonReturnableReason(
            stringTranslator = adapter.getStringTranslator(),
            nonReturnableReason = nonReturnableReason,
        )
    }

    private fun localizeOptions(proto: Product, adapter: WireAdapter): List<ProductOption> {
        val dbOptionsByToken = getNonDeletedOptions().associateBy { it.token.id }
        return proto.options.map { protoOption ->
            dbOptionsByToken[protoOption.token]?.localize(protoOption, adapter) ?: protoOption
        }
    }

    private fun localizeAttributeValues(
        proto: Product,
        adapter: WireAdapter,
        index: ProductLocalizationKeyIndex?,
    ): List<ProductTaxonomyAttributeValues> {
        val dbValuesByAttributeToken by lazy {
            getTaxonomyAttributeValues(includeDeleted = false)
                .filter { it.source in setOf(BRAND_TAG) }
                .groupBy { it.taxonomyAttributeToken.id }
        }
        return proto.attributeValues.map { protoGroup ->
            val dbValues = dbValuesByAttributeToken[protoGroup.attribute?.token] ?: return@map protoGroup
            protoGroup.copy(
                attribute = protoGroup.attribute?.let { protoAttribute ->
                    protoAttribute.copy(
                        name = adapter.toWire(dbValues.first().taxonomyAttribute).name ?: protoAttribute.name,
                    )
                },
                values = protoGroup.values.map { protoValue ->
                    val dbValue = dbValues.firstOrNull { it.isWiredAs(protoValue) } ?: return@map protoValue
                    if (index != null) {
                        DbBackendProductTaxonomyAttributeValue.localizeWithIndex(
                            proto = protoValue,
                            attributeToken = dbValue.taxonomyAttributeToken.id,
                            adapter = adapter,
                            index = index,
                            dbValue = { dbValue },
                        )
                    } else {
                        dbValue.localize(protoValue, adapter)
                    }
                },
            )
        }
    }

    /** Product information has no token, but each product has at most one row per field name. */
    private fun localizeProductInformation(proto: Product, adapter: WireAdapter): List<ProductInformation> {
        val dbInformationByFieldName = getProductInformation().associateBy { it.fieldName }
        return proto.productInformation.map { protoInformation ->
            dbInformationByFieldName[protoInformation.fieldName]?.localize(protoInformation, adapter)
                ?: protoInformation
        }
    }

    private fun localizeCustomizations(proto: Product, adapter: WireAdapter): List<ProductCustomization> {
        val dbCustomizationsByToken = getCustomizationsIncludingInactive().associateBy { it.token.id }
        return proto.customizations.map { protoCustomization ->
            dbCustomizationsByToken[protoCustomization.token]?.localize(protoCustomization, adapter)
                ?: protoCustomization
        }
    }

    override fun sync(event: ProductEvent) {
        this.token = event.token
        this.brandToken = event.brandToken
        this.createdAt = event.createdAt

        this.sourceVersion = event.version

        this.states.sync(event)
        this.brandAvailability.sync(event)

        this.isCustom = event.custom

        this.newScore = event.score
        this.makerBestSeller = event.makerBestSeller

        this.name = event.name
        this.nameLocalizableStringId = event.nameLocalizableStringId
        this.machineTranslatedEnglishName = event.machineTranslatedEnglishName

        this.description = event.description
        this.descriptionLocalizableStringId = event.descriptionLocalizableStringId

        this.madeInCountry = event.madeInCountry
        this.firstPurchasableAt = event.firstPurchasableAt

        this.taxonomyTypeToken = event.taxonomyTypeToken

        this.orderability.isPreorderable = event.preorderable
        this.orderability.expectedShipDate = event.expectedShipDate
        this.orderability.expectedShipWindowDays = event.expectedShipWindowDays
        this.orderability.minOrderQuantity = InventoryQuantity.Quantity(event.minOrderQuantity)
        this.orderability.perStyleMinOrderQuantity = InventoryQuantity.Quantity(event.perStyleMinOrderQuantity)
        this.orderability.unitMultiplier = event.unitMultiplier

        this.nonReturnableReason = event.nonReturnableReason
        this.merchandisingType = event.merchandisingType

        val extraData = event.extraDataForCatalogSync ?: return

        this.idempotenceToken = extraData.idempotenceToken
        this.shortDescription = extraData.shortDescription
        this.shortDescriptionLocalizableStringId = extraData.shortDescriptionLocalizableStringId
        this.testerPriceCents = extraData.testerPriceCents

        this.ignoredNonReturnableReason = extraData.ignoredNonReturnableReason
        this.nonResellableReason = extraData.nonResellableReason
    }

    override fun syncChildEntities(session: WriteSession, event: ProductEvent) {
        // for new entities, joins on child entities don't work unless database is synchronized by flushing
        // and session is refreshed.
        session.flush()
        session.refresh(this)

        super.syncChildEntities(session, event)
        // Can safely look up brand because backend monolith is the source of truth for brand, so we know it will exist
        // when we receive a product event.
        this.brand = BrandReferenceQueries.findByToken(session, event.brandToken)
        this.brandId = brand.id

        if (productVariationMaps.isEmpty()) {
            val existing = session.createYawnCriteria(DbBackendProductVariationMapTable) { variationMaps ->
                addEq(variationMaps.productToken, event.token)
            }.uniqueResult()
            if (existing != null) {
                productVariationMaps.add(existing)
            } else {
                val dbProductVariationMap = DbBackendProductVariationMap(event.token, event.brandToken)
                productVariationMaps.add(session.save(dbProductVariationMap))
            }
            variationMapId = variationMap.id
        }

        if (taxonomyTypeToken != null) {
            taxonomyType = session.createYawnCriteria(DbTaxonomyTypeTable) { taxonomyType ->
                addEq(taxonomyType.token, taxonomyTypeToken!!)
            }.uniqueResult()
        } else {
            taxonomyType = null
        }

        val extraData = event.extraDataForCatalogSync ?: return

        DbBackendProductTesterPrice.syncPrices(
            session = session,
            dbProduct = this,
            prices = event.testerPrices,
            deletedPrices = extraData.deletedTesterPrices,
        )

        // sync the images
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
    }

    override fun initialize(session: WriteSession, event: ProductEvent) = Unit

    private fun toWireImpl(wireAdapter: WireAdapter, options: List<ProductOption>): Product {
        wireAdapter.validateContext()

        val dbLocalizedData = wireAdapter.getDataForLocale(this)
        val hasAtsAndPreorderOptions = orderability.productOrderabilityCounts?.let {
            it.immediatelyOrderableOptionsCount != 0L && it.preorderableOptionsCount != 0L
        } ?: false

        val hasMixedShipDates = when {
            !orderability.isPreorderable -> false
            hasAtsAndPreorderOptions -> true
            else -> {
                val shipWindows = options.mapNotNullToSet {
                    ShippingWindow.from(it.expectedShipDate ?: 0L, it.expectedShipWindowDays ?: 0L)
                }

                shipWindows.size > 1
            }
        }
        val wiredCustomizations = getCustomizationsIncludingInactive().map { wireAdapter.toWire(it) }
        val testerPriceUsd = testerPrices
            .singleOrNull { !it.deleted && it.country == Country.USA }
            ?.let { wireAdapter.toWire(it) }
            ?.testerPrice

        val baseProduct = Product(
            token = token.id,
            id = id.longValue(),
            brandToken = brandToken.id,
            originalBrandName = brand.name,
            state = states.state,
            lifecycleState = states.lifecycleState,
            brandAvailability = brandAvailability.availability,
            allowSalesWhenOutOfStock = brandAvailability.allowSalesWhenOutOfStock,
            custom = merchandisingType == Product.MerchandisingType.CUSTOM,
            name = dbLocalizedData?.nameTranslation?.text ?: getUntranslatedName(),
            untranslatedName = getOriginalLocaleId()?.let { LocaleKey.parseOrNull(it) }?.let { getNameForLocale(it) },
            machineTranslatedEnglishName = machineTranslatedEnglishName,
            newScore = newScore,
            makerBestSeller = makerBestSeller,
            makerRelativePosition = null,
            shortDescription = dbLocalizedData?.shortDescriptionTranslation?.text
                ?: shortDescription
                ?: dbLocalizedData?.descriptionTranslation?.text?.let { truncate(it, MAX_SHORT_DESCRIPTION_LENGTH) }
                ?: description?.let { truncate(it, MAX_SHORT_DESCRIPTION_LENGTH) },
            description = (dbLocalizedData?.descriptionTranslation?.text ?: description)?.let {
                truncate(it, MAX_PRODUCT_DESCRIPTION_LENGTH)
            },
            testerPriceCents = testerPriceUsd?.amountCents,
            testerPrice = testerPriceUsd,
            testerPrices = testerPrices.map { wireAdapter.toWire(it) },
            unitMultiplier = orderability.unitMultiplier,
            options = options,
            customizations = wiredCustomizations,
            customizationsV2 = ProductCustomizationsV2Converter.toV2(wiredCustomizations),
            images = getWiredSortedImages(wireAdapter),
            backorderedUntilDate = states.backorderedUntilDate?.millis,
            version = version,
            createdAt = createdAt.millis,
            updatedAt = updatedAt.millis,
            idempotenceToken = idempotenceToken,
            madeInCountry = madeInCountry?.name,
            minOrderQuantity = orderability.minOrderQuantity.quantity,
            perStyleMinOrderQuantity = orderability.perStyleMinOrderQuantity.quantity,
            variationMap = wireAdapter.toWire(variationMap),
            preorderable = orderability.isPreorderable,
            expectedShipDate = orderability.expectedShipDate?.millis,
            expectedShipWindowDays = orderability.expectedShipWindowDays?.toLong(),
            orderByDate = brandAvailability.orderByDate?.millis,
            keepActivePastOrderByDate = brandAvailability.keepActivePastOrderByDate,
            hasPrePacksAvailable = false,
            nonResellableReason = nonResellableReason,
            taxonomyType = taxonomyType?.let { wireAdapter.toWire(it) },
            firstPurchasableAt = firstPurchasableAt?.millis,
            productInformation = getProductInformation()
                .filter { it.fieldContent.isNotBlank() }
                .map { wireAdapter.toWire(it) },
            attributeValues = getProductTaxonomyAttributeValues(wireAdapter),
            originalLocaleId = getOriginalLocaleId(),
            productOrderabilityCounts = orderability.productOrderabilityCounts?.let { wireAdapter.toWire(it) },
            hasMixedShipDates = hasMixedShipDates,
            merchandisingType = merchandisingType,
        ).run {
            copy(
                styleGroups = getStyleGroups(this),
            )
        }

        return baseProduct.completeNonReturnableReason(wireAdapter.getStringTranslator(), nonReturnableReason)
    }

    private fun getStyleGroups(
        partialProduct: Product,
        untranslatedSizeValueByOptionToken: () -> Map<String?, String?> = {
            getNonDeletedOptions().associate { it.token.id to it.getSizeVariationValue() }
        },
        sizeEntryValues: () -> List<String>? = {
            variationMap.entries.singleOrNull { it.type == ProductVariationType.SIZE }?.values
        },
    ): Map<String, Product.OptionTokenList> {
        val sizeValues = sizeEntryValues() ?: return mapOf()

        val sizeIndexMap = sizeValues.withIndex().associate { it.value to it.index }
        val sizeValueByOptionToken = untranslatedSizeValueByOptionToken()
        return partialProduct.options.groupBy { it.getStyleName() ?: "" }
            .mapValues { entry ->
                // need some data which will be consistent for all options of the same style, so just use
                // the first option
                val firstOption = entry.value.first()
                Product.OptionTokenList(
                    optionTokens = entry.value
                        .sortedBy { option ->
                            val sizeValue = sizeValueByOptionToken[option.token]
                            if (sizeValue == null) {
                                logger.warn("Missing size variations for $token ${option.token}")
                                return@sortedBy -1
                            }
                            sizeIndexMap[sizeValue] ?: -1
                        }
                        .map { it.token!! },
                    sellingMethod = getStyleSellingMethod(partialProduct, firstOption),
                    styleVariations = firstOption.variations.filter { !it.isSize() },
                )
            }
    }

    private fun getStyleSellingMethod(partialProduct: Product, option: ProductOption): Product.SellingMethod {
        return when {
            partialProduct.isOptionNotForIndividualSale(option) -> Product.SellingMethod.PREPACK
            orderability.isOpenSizing -> Product.SellingMethod.PER_STYLE_MOQ
            else -> Product.SellingMethod.CASE
        }
    }

    private fun getProductTaxonomyAttributeValues(wireAdapter: WireAdapter): List<ProductTaxonomyAttributeValues> {
        return getTaxonomyAttributeValues(includeDeleted = false)
            .filter { it.source in setOf(BRAND_TAG) }
            .groupBy { it.taxonomyAttribute }
            .mapNotNull { (dbAttribute, dbProductTaxonomyAttributeValues) ->
                ProductTaxonomyAttributeValues(
                    attribute = dbAttribute.toProductTaxonomyAttribute(wireAdapter),
                    values = dbProductTaxonomyAttributeValues.map { wireAdapter.toWire(it) },
                )
            }
    }

    companion object {
        const val WIRE_CACHE_NAME = "wire-cache:products"
        private val WIRE_CACHE_LEVELS = setOf(
            WireCache.Companion.CacheLevel.Redis,
            WireCache.Companion.CacheLevel.Dynamo,
            WireCache.Companion.CacheLevel.Rds,
        )
        val WIRE_CACHE_CONFIG = WireCacheConfig(
            name = WIRE_CACHE_NAME,
            size = 500_000L,
            dynamoTable = "wire_cache_products",
            dynamoAverageTTL = Duration.ofDays(150),
            levels = WIRE_CACHE_LEVELS,
            isDynamoLocalizable = true,
        )

        const val MAX_DESCRIPTION_LENGTH = 65536

        val DbProductReference.referencedId: Id<DbBackendProduct>
            get() = this.id.castAs()

        val DbProductReferenceById.referencedId: Id<DbBackendProduct>
            get() = this.id.castAs()

        fun <T : DbEntity, DEF : YawnTableDef<T, T>> EntityYawnQueryBuilder<T, DEF>.withProductToken(
            productToken: Token<PRODUCT>,
            property:
            DEF.() -> YawnTableDef<T, *>.JoinColumnDefWithForeignKey<
                DbBackendProduct,
                DbBackendProductTableDef<T>,
                Id<DbBackendProduct>,
                >,
        ): EntityYawnQueryBuilder<T, DEF> {
            return applyFilter { addEqProductToken(it.property(), productToken) }
        }

        fun <T : DbEntity, DEF : YawnTableDef<T, T>> EntityYawnQueryScope<T, DEF>.addEqProductToken(
            property:
            YawnTableDef<T, *>.JoinColumnDefWithForeignKey<
                DbBackendProduct,
                DbBackendProductTableDef<T>,
                Id<DbBackendProduct>,
                >,
            productToken: Token<PRODUCT>,
        ) {
            val idFromTokenQuery = createProjectedDetachedCriteria(DbBackendProductTable) { products ->
                addEq(products.token, productToken)
                project(products.id)
            }

            addEq(property, idFromTokenQuery)
        }
    }
}

@Suppress("MustHaveTypedSessionWithDbEntity")
fun DbBackendProduct.toProductReference(): DbProductReference {
    return DbProductReference.create(
        id = this.id.castAs(),
        token = this.token,
        brand = this.brand,
        brandToken = this.brandToken,
        untranslatedName = this.getUntranslatedName(),
        states = this.states.toBackendStatesData(),
    )
}

/** Free-form number and text values have no value token, so their raw value is all that ties them to a row. */
private fun DbBackendProductTaxonomyAttributeValue.isWiredAs(proto: ProductTaxonomyAttributeValue): Boolean {
    val valueToken = taxonomyAttributeValueToken
        ?: return proto.token == null && proto.intValue == intValue && proto.strValue == strValue
    return proto.token == valueToken.id
}
