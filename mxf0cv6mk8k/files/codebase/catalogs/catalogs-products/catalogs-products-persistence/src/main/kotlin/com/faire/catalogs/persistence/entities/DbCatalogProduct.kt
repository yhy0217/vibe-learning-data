package com.faire.catalogs.persistence.entities

import com.faire.address.Country
import com.faire.catalogs.persistence.DbCatalogProductTaxonomyAttributeValue
import com.faire.catalogs.persistence.entities.DbCatalogProductBrandAvailabilityData
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOrderabilityData
import com.faire.catalogs.persistence.entities.DbCatalogProductStatesData
import com.faire.catalogs.persistence.entities.DbCatalogProductTesterPrice
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap
import com.faire.catalogs.persistence.entities.asProductImageCandidates
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage
import com.faire.catalogs.persistence.search.RecomputeBrandProductSearchIndexOnUpdate
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttribute
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyType
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.persistence.translations.entities.DbCatalogsExposedLocalizableEntity
import com.faire.catalogs.product_change_history.api.ProductChangeHistoryLoggedEntity
import com.faire.catalogs.product_listing_quality.api.DbListingQualityProduct
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductLocalizedDataEvent
import com.faire.catalogs.products.entities.EntityUpdateStatus
import com.faire.catalogs.products.entities.ProductOptionUpdateStatuses
import com.faire.catalogs.products.entities.ProductOptionUpdateStatuses.Companion.associateToStatuses
import com.faire.catalogs.products.entities.ProductUpdateStatus
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.common.Descriptions
import com.faire.common.Descriptions.MAX_PRODUCT_DESCRIPTION_LENGTH
import com.faire.common.Descriptions.MAX_SHORT_DESCRIPTION_LENGTH
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.WireCacheConfig
import com.faire.core.cache.getProtoAdapter
import com.faire.core.cache.refresh.RefreshWireCacheOnUpdate
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.ProductCustomizationsV2Converter
import com.faire.core.protos.ShippingWindow
import com.faire.core.protos.completeNonReturnableReason
import com.faire.core.protos.getStyleName
import com.faire.core.protos.isOptionNotForIndividualSale
import com.faire.core.protos.isSize
import com.faire.entity_version.child_entity.ExecuteParentUpdateOutOfBand
import com.faire.images.ProductImageViews
import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.DbLocalizableEntity
import com.faire.localization.DbLocalizedEntity
import com.faire.localization.DynamoLocalizableWriter
import com.faire.localization.IndexedDynamoLocalizable
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.LocalizationKeyIndex
import com.faire.localization.LocalizationKeyIndexEntries
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.persistence.accessReplicatedAsNotNull
import com.faire.product.DbEntityWithProductToken
import com.faire.product.ProductLocalizationKeyIndex
import com.faire.product.ProductsTableDatabaseConstraints.DESCRIPTION_MAX_LENGTH
import com.faire.product.ProductsTableDatabaseConstraints.NAME_MAX_LENGTH
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.ProductAttributeValueSource.BRAND_TAG
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.TaxonomyType
import com.faire.taxonomy.ProductTaxonomyAttributeValueSourceSelector.Companion.EXCLUSION_SOURCES
import com.faire.yawn.YawnEntity
import com.squareup.wire.ProtoAdapter
import org.hibernate.annotations.BatchSize
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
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
import javax.persistence.OrderBy
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version
import com.faire.images.ProductImageOrderingAndSelection as ProductImages

private val logger = Logger.getLogger(ProductArea.PRODUCTS_API)

@YawnEntity
@TagProductArea(ProductArea.PRODUCTS_API)
@BatchSize(size = 100)
@Entity
@Table(name = "products")
@ExecuteParentUpdateOutOfBand
@RefreshWireCacheOnUpdate
@LoggedEntity
@ProductChangeHistoryLoggedEntity
class DbCatalogProduct() :
    DbTimestampedEntity(),
    DbExposedEntity<PRODUCT>,
    DbListingQualityProduct,
    DbEntityWithProductToken,
    PublishableEntity<ProductEvent>,
    DbCatalogsExposedLocalizableEntity<DbCatalogProduct.DbLocalizedData, PRODUCT>,
    DbDisplayableEntity<DbCatalogImage>,
    DynamoLocalizableWireable<Product>,
    DynamoLocalizableWriter,
    IndexedDynamoLocalizable,
    SerializableForHibernateBugHHH7668 {

    @Column(insertable = true, updatable = false, nullable = false)
    override lateinit var id: Id<DbCatalogProduct>
        protected set

    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.CORE_DATA)
    @Column
    override lateinit var updatedAt: DateTime

    @Column
    @Version
    override var version: Long = 0
        protected set

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT>
        protected set

    override val associatedProductToken: Token<PRODUCT>
        get() = token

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

    override fun shouldBeTranslated(): Boolean = when {
        isE2eTestProduct() -> true
        states.isPublished -> true
        merchandisingType == Product.MerchandisingType.CUSTOM -> true
        merchandisingType == Product.MerchandisingType.DISPLAY -> true
        else -> false
    }

    override fun getTargetLocales(): Set<LocaleKey>? = when {
        isE2eTestProduct() -> setOf(LocaleKey.ENGLISH)
        states.isPublished -> null
        merchandisingType == Product.MerchandisingType.CUSTOM ||
            merchandisingType == Product.MerchandisingType.DISPLAY -> null
        else -> setOf()
    }

    override fun getLocalesToRefresh(field: LocalizableField): Set<LocaleKey> = when (field) {
        LocalizableField.PRODUCTS__DESCRIPTION ->
            localizedData.mapNotNullToSet { if (it.descriptionTranslation != null) it.localeKey else null }
        LocalizableField.PRODUCTS__SHORT_DESCRIPTION ->
            localizedData.mapNotNullToSet { if (it.shortDescriptionTranslation != null) it.localeKey else null }
        else -> setOf()
    }

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var brand: DbCatalogBrand
        protected set

    @Column(name = "brand_token")
    override lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    var isCustom = false

    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.CORE_DATA)
    @Column(nullable = false, length = NAME_MAX_LENGTH)
    var name: String = ""
        protected set

    @LocalizableStringIdField(
        sourceProperty = "name",
        field = LocalizableField.PRODUCTS__NAME,
    )
    @Column(nullable = true)
    var nameLocalizableStringId: LocalizableStringIdentifier? = null

    override fun getUntranslatedName(): String {
        return name
    }

    @Deprecated(
        "Reads legacy CRDB translations. Fetch the name through " +
            "com.faire.core.localization.DynamoLocalizedFieldFetcher instead and use this only as the `?:` " +
            "fallback after that fetch. See KDoc on DynamoLocalizedFieldFetcher on fetching product translations " +
            "through dynamo.",
    )
    fun getNameForLocale(localeKey: LocaleKey): String {
        return getDataForLocale(localeKey)?.nameTranslation?.text ?: name
    }

    fun setName(
        session: WriteSession,
        newName: String,
        localeKey: LocaleKey,
    ) {
        name = newName
        setNonNullableField(
            session,
            localeKey,
            newName,
            DbLocalizedData::nameTranslation,
        )
    }

    @Column
    var machineTranslatedEnglishName: String? = null

    @Column
    var shortDescription: String? = null
        protected set

    @LocalizableStringIdField(
        sourceProperty = "shortDescription",
        field = LocalizableField.PRODUCTS__SHORT_DESCRIPTION,
    )
    @Column(nullable = true)
    var shortDescriptionLocalizableStringId: LocalizableStringIdentifier? = null

    fun setShortDescription(
        session: WriteSession,
        newShortDescription: String?,
        localeKey: LocaleKey,
    ) {
        shortDescription = newShortDescription
        setNullableField(
            session,
            localeKey,
            newShortDescription,
            DbLocalizedData::shortDescriptionTranslation,
        )
    }

    @Column(length = DESCRIPTION_MAX_LENGTH)
    override var description: String? = null
        protected set

    @LocalizableStringIdField(
        sourceProperty = "description",
        field = LocalizableField.PRODUCTS__DESCRIPTION,
    )
    @Column(nullable = true)
    var descriptionLocalizableStringId: LocalizableStringIdentifier? = null

    fun getUntranslatedDescription(): String? {
        return description
    }

    @Deprecated(
        "Reads legacy CRDB translations. Fetch the description through " +
            "com.faire.core.localization.DynamoLocalizedFieldFetcher instead and use this only as the `?:` " +
            "fallback after that fetch. See KDoc on DynamoLocalizedFieldFetcher on fetching product translations " +
            "through dynamo.",
    )
    fun getDescriptionForLocale(localeKey: LocaleKey): String? {
        return (getDataForLocale(localeKey)?.descriptionTranslation?.text ?: description)?.let {
            Descriptions.truncate(it, MAX_PRODUCT_DESCRIPTION_LENGTH)
        }
    }

    fun setDescription(
        session: WriteSession,
        newDescription: String?,
        localeKey: LocaleKey,
    ) {
        description = newDescription
        setNullableField(
            session,
            localeKey,
            newDescription,
            DbLocalizedData::descriptionTranslation,
        )
    }

    @Column
    var machineTranslatedEnglishDescription: String? = null

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "product")
    override var localizedData: MutableList<DbLocalizedData> = mutableListOf()
        protected set

    override fun getDataForLocale(localeKey: LocaleKey): DbLocalizedData? {
        // Don't bother translating for E2E products for now.
        return if (isE2eTestProduct()) null else super.getDataForLocale(localeKey)
    }

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "productToken", referencedColumnName = "token")
    private val options = mutableListOf<DbCatalogProductOption>()

    override val optionsIncludingDeleted: List<DbCatalogProductOption>
        get() = options

    override fun getNonDeletedOptions(): List<DbCatalogProductOption> {
        return optionsIncludingDeleted.filter { !it.states.isDeleted }
    }

    fun addOption(option: DbCatalogProductOption) {
        if (states.isDeleted && !isCustom) {
            logger.error(Exception(), "Adding option to deleted product $token")
            option.states.delete() // Defensive code
        }
        if (option.token !in options.map { it.token }) {
            options.add(option)
        }
    }

    @Column
    var testerPriceCents: Long? = null

    @Column
    @Deprecated(
        message = "newScore hasn't been updated since Aug 2022, use GenericProductTokenRecommender instead",
        replaceWith = ReplaceWith("GenericProductTokenRecommender"),
    )
    var newScore = 0L

    @Column
    var makerBestSeller: Boolean = false

    // TODO(ryan.orr): clean up and refactor non-returnable logic
    @Column
    @Enumerated(EnumType.STRING)
    var nonReturnableReason: Product.NonReturnableReason? = null

    /**
     * When set, will prevent the product from having the non-returnable reason.
     * The product may still be non-returnable due to another reason
     */
    @Column
    @Enumerated(EnumType.STRING)
    var ignoredNonReturnableReason: Product.NonReturnableReason? = null

    @Column
    @Enumerated(EnumType.STRING)
    var nonResellableReason: Product.NonResellableReason? = null

    @Column
    var idempotenceToken: String? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var madeInCountry: Country? = null

    @Column
    @Enumerated(EnumType.STRING)
    var merchandisingType: Product.MerchandisingType = Product.MerchandisingType.REGULAR

    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.CORE_DATA)
    @Embedded
    var orderability: DbCatalogProductOrderabilityData = DbCatalogProductOrderabilityData()
        protected set

    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.CORE_DATA)
    @Embedded
    var brandAvailability: DbCatalogProductBrandAvailabilityData = DbCatalogProductBrandAvailabilityData()
        protected set

    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.CORE_DATA)
    @Embedded
    var states: DbCatalogProductStatesData = DbCatalogProductStatesData()
        protected set

    fun delete(): ProductUpdateStatus {
        val productOptionUpdateStatuses = if (!isCustom) {
            optionsIncludingDeleted.asSequence()
                // don't re-delete options - this obfuscates our entity change logs
                .filter { !it.states.isDeleted }
                .associateToStatuses { option ->
                    option.token to option.states.delete()
                }
        } else {
            ProductOptionUpdateStatuses.EMPTY
        }

        return EntityUpdateStatus.merge(
            states.delete(),
            ProductUpdateStatus.from(productOptionUpdates = productOptionUpdateStatuses),
        )
    }

    fun setCustomAndDeleted() {
        isCustom = true
        states.delete()
    }

    fun updateNonReturnableReason(nonReturnableReason: Product.NonReturnableReason?) {
        if (ignoredNonReturnableReason != nonReturnableReason) {
            this.nonReturnableReason = nonReturnableReason
        }
    }

    fun setPublishedAndForSale(dateTime: DateTime): ProductUpdateStatus {
        return EntityUpdateStatus.merge(
            states.publishAndForSale(),
            maybeSetFirstPurchasableAt(dateTime),
        )
    }

    fun publishWithoutSettingFirstPurchasableAt(): ProductUpdateStatus = states.publish()

    @OneToMany(fetch = FetchType.LAZY, targetEntity = DbCatalogBrandProductTagRelation::class)
    @JoinColumn(name = "product_token", referencedColumnName = "token", updatable = false)
    var brandProductTagRelations: List<DbCatalogBrandProductTagRelation> = listOf()

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "taxonomyTypeToken",
        referencedColumnName = "token",
        nullable = true,
        updatable = false,
        insertable = false,
    )
    var taxonomyType: DbCatalogTaxonomyType? = null
        set(value) {
            field = value
            taxonomyTypeToken = value?.token
        }

    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.CORE_DATA)
    @Column(nullable = true, updatable = true, insertable = false)
    var taxonomyTypeToken: Token<TAXONOMY_TYPE>? = null
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_token",
        referencedColumnName = "token",
        nullable = false,
        updatable = false,
        insertable = false,
    )
    private val taxonomyAttributeValues = mutableListOf<DbCatalogProductTaxonomyAttributeValue>()

    fun getTaxonomyAttributeValues(includeDeleted: Boolean): List<DbCatalogProductTaxonomyAttributeValue> {
        return if (includeDeleted) {
            taxonomyAttributeValues.filter { it.source !in EXCLUSION_SOURCES }
        } else {
            taxonomyAttributeValues.filter { !it.deleted && it.source !in EXCLUSION_SOURCES }
        }
    }

    fun getExcludedTaxonomyAttributeValues(
        includeDeleted: Boolean,
    ): List<DbCatalogProductTaxonomyAttributeValue> {
        return if (includeDeleted) {
            taxonomyAttributeValues.filter { it.source in EXCLUSION_SOURCES }
        } else {
            taxonomyAttributeValues.filter { !it.deleted && it.source in EXCLUSION_SOURCES }
        }
    }

    fun addTaxonomyAttributeValue(dbProductTaxonomyAttributeValue: DbCatalogProductTaxonomyAttributeValue) {
        taxonomyAttributeValues.add(dbProductTaxonomyAttributeValue)
    }

    fun taggedWithTaxonomyAttributeValue(
        sources: Set<ProductAttributeValueSource>,
        taxonomyAttributeValue: Token<TAXONOMY_ATTRIBUTE_VALUE>,
    ): Boolean {
        return getTaxonomyAttributeValues(includeDeleted = false)
            .any { it.source in sources && it.taxonomyAttributeValueToken == taxonomyAttributeValue }
    }

    /**
     * The first time the product was able to be purchased at.
     * This is the same as the first time the product was in LifecycleState.PUBLISHED && State.FOR_SALE
     */
    @Column(nullable = true)
    var firstPurchasableAt: DateTime? = null
        protected set

    fun maybeSetFirstPurchasableAt(dateTime: DateTime): ProductUpdateStatus {
        val currentFirstPurchasableAt = firstPurchasableAt

        if (firstPurchasableAt == null && isPurchasable()) {
            firstPurchasableAt = dateTime
        }

        return ProductUpdateStatus.from(hasProductUpdates = currentFirstPurchasableAt != firstPurchasableAt)
    }

    override fun getDataForOriginalLocale(): DbLocalizedData? {
        return super.getDataForOriginalLocale()
    }

    @OneToMany(fetch = FetchType.LAZY, orphanRemoval = true)
    @JoinColumn(name = "productToken", referencedColumnName = "token")
    private val catalogProductVariationMaps = mutableListOf<DbCatalogProductVariationMap>()

    val variationMap: DbCatalogProductVariationMap
        get() = catalogProductVariationMaps.single()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "productToken", referencedColumnName = "token")
    private val productInformation = mutableListOf<DbCatalogProductInformation>()

    fun getProductInformation(): List<DbCatalogProductInformation> = productInformation.toList()

    fun addInformation(productInformation: DbCatalogProductInformation) {
        this.productInformation.add(productInformation)
    }

    @OneToMany(fetch = FetchType.LAZY, orphanRemoval = true)
    @JoinColumn(name = "productToken", referencedColumnName = "token")
    var allTesterPrices = mutableListOf<DbCatalogProductTesterPrice>()
        protected set

    val testerPrices: List<DbCatalogProductTesterPrice>
        get() = allTesterPrices.filter { !it.deleted }

    /**
     * Selects the product's best image, preserving direct product images before option fallback images.
     *
     * Among option fallback images, prefers images from options that are for-sale now, then options that are
     * out-of-stock but otherwise available, before falling back to any other option's image. This mirrors
     * quick-add's own option preference (see `QuickAddProductsFetcher.fetchAvailableOptionOrNull`), so the
     * displayed image matches the option quick-add would actually add to cart.
     */
    override fun getBestImage(): DbCatalogImage? {
        val directCandidates = images.asProductImageCandidates(ProductImages.Relationship.DIRECT_PRODUCT)
        val (forSaleOptions, remainingOptions) = options.partition { it.states.isForSale }
        val (salesPausedOptions, otherOptions) = remainingOptions.partition { it.states.isSalesPaused }

        return selectBestImageFromOptionFallback(directCandidates, forSaleOptions)
            ?: selectBestImageFromOptionFallback(listOf(), salesPausedOptions)
            ?: selectBestImageFromOptionFallback(listOf(), otherOptions)
    }

    private fun selectBestImageFromOptionFallback(
        directCandidates: List<ProductImages.Candidate<DbCatalogImage>>,
        options: List<DbCatalogProductOption>,
    ): DbCatalogImage? {
        val candidates = directCandidates + options.flatMap { option ->
            option.images.asProductImageCandidates(ProductImages.Relationship.OPTION_IN_PRODUCT_CONTEXT)
        }

        return ProductImages.selectImage(
            candidates = candidates,
            selection = ProductImages.Selection.PRODUCT_PRIMARY,
            imageView = ProductImageViews.dbImageEntity,
        )
    }

    fun getAllProductAndOptionImages(): Set<DbCatalogImage> {
        return images + getNonDeletedOptions().flatMap { it.images }
    }

    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "product_image_joins",
        joinColumns = [JoinColumn(name = "product_token", referencedColumnName = "token")],
        inverseJoinColumns = [JoinColumn(name = "image_token", referencedColumnName = "token")],
    )
    override var images = mutableSetOf<DbCatalogImage>()
        protected set

    override fun setImages(images: Collection<DbCatalogImage>): DbCatalogProduct {
        this.images = images.toMutableSet()
        return this
    }

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "productToken", referencedColumnName = "token", updatable = false, insertable = false)
    @OrderBy("orderIndex ASC")
    private val customizations = mutableListOf<DbCatalogProductCustomization>()

    fun addCustomization(customization: DbCatalogProductCustomization) {
        customizations.add(customization)
    }

    fun reorderCustomizations(customizationsInRequestedOrder: List<DbCatalogProductCustomization>) {
        val requestedTokens = customizationsInRequestedOrder.mapToSet { it.token }
        if (!getActiveCustomizations().all { it.token in requestedTokens }) {
            return
        }
        val requestedCustomizations = customizationsInRequestedOrder.distinctBy { it.token }
        val deactivatedCustomizations = customizations.filterNot { it.token in requestedTokens }
        (requestedCustomizations + deactivatedCustomizations).forEachIndexed { orderIndex, customization ->
            customization.orderIndex = orderIndex
        }
        customizations.sortBy { it.orderIndex }
    }

    fun getActiveCustomizations(): List<DbCatalogProductCustomization> = customizations.filter { it.active }

    fun getCustomizationsIncludingInactive(): List<DbCatalogProductCustomization> = customizations.toList()

    fun updateTranslations(session: WriteSession) {
        // Kick these localizedDatas to start getting translations for the product.
        val localizedData = getDataForOriginalLocale()
        if (localizedData != null) {
            session.update(localizedData)
        }
        for (customization in getCustomizationsIncludingInactive()) {
            session.update(customization.getDataForOriginalLocale() ?: continue)
        }
    }

    @Transient
    override var isDirty: Boolean = false

    override fun getCacheName(): String {
        return WIRE_CACHE_NAME
    }

    override fun incVersion() {
        version += 1
    }

    fun decVersion() {
        version -= 1
    }

    override fun setDirty() {
        isDirty = true
    }

    override fun protoAdapter(): ProtoAdapter<Product> = getProtoAdapter()

    fun getLocalizedDataForLocale(
        localeKey: LocaleKey,
    ): DbLocalizedData? {
        return getDataForLocale(localeKey)
    }

    fun updateTaxonomyTypeAndNonReturnableReason(
        session: WriteSession,
        dbTaxonomyType: DbCatalogTaxonomyType?,
        nonReturnableReason: Product.NonReturnableReason?,
        nonResellableReason: Product.NonResellableReason?,
    ) {
        taxonomyType = dbTaxonomyType
        if (this.ignoredNonReturnableReason != nonReturnableReason) {
            this.nonReturnableReason = nonReturnableReason
        }
        this.nonResellableReason = nonResellableReason
    }

    fun getWiredOptions(wireAdapter: WireAdapter): List<ProductOption> {
        return wireAdapter.toWire(
            getNonDeletedOptions()
                .sortedWith(
                    compareBy<DbCatalogProductOption> { it.createdAt.millis }
                        .thenBy { it.id },
                ),
        )
    }

    fun getWiredSortedImages(wireAdapter: WireAdapter): List<Image> {
        return ProductImages.orderImages(
            candidates = images.asProductImageCandidates(ProductImages.Relationship.DIRECT_PRODUCT),
            ordering = ProductImages.Ordering.PRODUCT_PROTO_IMAGE_LIST,
            imageView = ProductImageViews.dbImageEntity,
        ).map { image -> wireAdapter.toWire(image) }
    }

    fun getWiredBestImage(wireAdapter: WireAdapter): Image? {
        return getBestImage()?.let { wireAdapter.toWire(it) }
    }

    fun getLocalizedData(wireAdapter: WireAdapter): DbLocalizedData? {
        return wireAdapter.getDataForLocale(this)
    }

    fun isE2eTestProduct(): Boolean {
        return brand.name.startsWith("Some Test Brand")
            || brand.name.startsWith("E2E Test")
            || brand.name.startsWith("Test E2E")
    }

    fun isPurchasable(): Boolean = states.isForSale && brand.active

    fun isSoldInPrePacks(): Boolean = getNonDeletedOptions().any { it.orderability.soldInPrePacks }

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
        val dbLocalizedData by lazy { adapter.getDataForLocale(this) }
        val localizedCustomizations = localizeCustomizations(proto, adapter)
        val localizedProduct = proto.copy(
            name = adapter.localize(this, DbCatalogProduct::name)?.ifEmpty { null }
                ?: dbLocalizedData?.nameTranslation?.text
                ?: proto.name,
            shortDescription = adapter.localize(this, DbCatalogProduct::shortDescription)?.ifEmpty { null }
                ?: dbLocalizedData?.shortDescriptionTranslation?.text
                ?: adapter.localize(this, DbCatalogProduct::description)?.let {
                    Descriptions.truncate(it, MAX_SHORT_DESCRIPTION_LENGTH)
                }?.ifEmpty { null }
                ?: dbLocalizedData?.descriptionTranslation?.text?.let { Descriptions.truncate(it, MAX_SHORT_DESCRIPTION_LENGTH) }
                ?: proto.shortDescription
                ?: proto.description?.let { Descriptions.truncate(it, MAX_SHORT_DESCRIPTION_LENGTH) },
            description = (
                adapter.localize(this, DbCatalogProduct::description)?.ifEmpty { null }
                    ?: dbLocalizedData?.descriptionTranslation?.text
                    ?: proto.description
                )?.let { Descriptions.truncate(it, MAX_PRODUCT_DESCRIPTION_LENGTH) },
            variationMap = proto.variationMap?.let { this.variationMap.localize(it, adapter) },
            productInformation = localizeProductInformation(proto, adapter),
            customizations = localizedCustomizations,
            customizationsV2 = ProductCustomizationsV2Converter.toV2(localizedCustomizations),
            attributeValues = localizeAttributeValues(proto = proto, adapter = adapter),
            options = localizeOptions(proto, adapter),
            taxonomyType = proto.taxonomyType?.let { localizeTaxonomyType(it, adapter) },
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
     * Nested taxonomy text (the type's name and group name, attribute names and constrained values) also resolves from
     * the string ids the index records under each taxonomy root, which resolve nothing while that root's read toggle is
     * off. A field without such text falls back to its taxonomy entity's CRDB translation, then the raw text.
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
            DbCatalogProductCustomization.localizeWithIndex(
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
                    ?.let { Descriptions.truncate(it, MAX_SHORT_DESCRIPTION_LENGTH) }
                ?: dbLocalizedData?.descriptionTranslation?.text?.let { Descriptions.truncate(it, MAX_SHORT_DESCRIPTION_LENGTH) }
                ?: proto.shortDescription
                ?: proto.description?.let { Descriptions.truncate(it, MAX_SHORT_DESCRIPTION_LENGTH) },
            description = (
                adapter.localizeFieldByIndex(index, ProductLocalizationKeyIndex.description)?.ifEmpty { null }
                    ?: dbLocalizedData?.descriptionTranslation?.text
                    ?: proto.description
                )?.let { Descriptions.truncate(it, MAX_PRODUCT_DESCRIPTION_LENGTH) },
            variationMap = proto.variationMap?.let { protoVariationMap ->
                DbCatalogProductVariationMap.localizeWithIndex(
                    proto = protoVariationMap,
                    adapter = adapter,
                    index = index,
                    dbVariationMap = { this.variationMap },
                )
            },
            productInformation = proto.productInformation.map { protoInformation ->
                DbCatalogProductInformation.localizeWithIndex(
                    proto = protoInformation,
                    adapter = adapter,
                    index = index,
                    dbInformation = { protoInformation.fieldName?.let { dbInformationByFieldName[it] } },
                )
            },
            customizations = localizedCustomizations,
            customizationsV2 = ProductCustomizationsV2Converter.toV2(localizedCustomizations),
            attributeValues = localizeAttributeValuesWithIndex(proto = proto, adapter = adapter, index = index),
            options = proto.options.map { protoOption ->
                DbCatalogProductOption.localizeWithIndex(
                    proto = protoOption,
                    adapter = adapter,
                    index = index,
                    dbOption = { protoOption.token?.let { dbOptionsByToken[it] } },
                )
            },
            taxonomyType = proto.taxonomyType?.let { protoType ->
                DbCatalogTaxonomyType.localizeWithIndex(
                    proto = protoType,
                    adapter = adapter,
                    index = index,
                    dbType = { taxonomyType },
                )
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

    /**
     * Nested taxonomy is cached with raw column text, since its `toWire` runs under the raw adapter. Wiring the
     * taxonomy entity through [adapter] re-localizes it in the user's locale, and checks the taxonomy root's own
     * Dynamo read toggle rather than the product's.
     */
    private fun localizeTaxonomyType(proto: TaxonomyType, adapter: WireAdapter): TaxonomyType {
        val wired = taxonomyType?.let { adapter.toWire(it) } ?: return proto
        return proto.copy(name = wired.name, groupName = wired.groupName, cleanName = wired.cleanName)
    }

    private fun localizeAttributeValues(proto: Product, adapter: WireAdapter): List<ProductTaxonomyAttributeValues> {
        val dbValuesByAttributeToken by lazy { brandTaggedTaxonomyAttributeValuesByAttributeToken() }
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
                    dbValue.localize(protoValue, adapter)
                },
            )
        }
    }

    /**
     * [localizeAttributeValues] from the product's [index]: taxonomy text comes from the string ids it records under
     * each attribute's root, and the product's attribute value rows load only for a field it has no text for.
     */
    private fun localizeAttributeValuesWithIndex(
        proto: Product,
        adapter: WireAdapter,
        index: ProductLocalizationKeyIndex,
    ): List<ProductTaxonomyAttributeValues> {
        val dbValuesByAttributeToken by lazy { brandTaggedTaxonomyAttributeValuesByAttributeToken() }
        return proto.attributeValues.map { protoGroup ->
            val protoAttribute = protoGroup.attribute
            val attributeToken = protoAttribute?.token ?: return@map protoGroup
            val dbValues by lazy { dbValuesByAttributeToken[attributeToken].orEmpty() }
            protoGroup.copy(
                attribute = DbCatalogTaxonomyAttribute.localizeWithIndex(
                    proto = protoAttribute,
                    adapter = adapter,
                    index = index,
                    dbAttribute = { dbValues.firstOrNull()?.taxonomyAttribute },
                ),
                values = protoGroup.values.map { protoValue ->
                    DbCatalogProductTaxonomyAttributeValue.localizeWithIndex(
                        proto = protoValue,
                        attributeToken = attributeToken,
                        adapter = adapter,
                        index = index,
                        dbValue = { dbValues.firstOrNull { it.isWiredAs(protoValue) } },
                    )
                },
            )
        }
    }

    private fun brandTaggedTaxonomyAttributeValuesByAttributeToken():
        Map<String, List<DbCatalogProductTaxonomyAttributeValue>> {
        return getTaxonomyAttributeValues(includeDeleted = false)
            .filter { it.source in setOf(BRAND_TAG) }
            .groupBy { it.taxonomyAttributeToken.id }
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

    private fun localizeOptions(proto: Product, adapter: WireAdapter): List<ProductOption> {
        val dbOptionsByToken = getNonDeletedOptions().associateBy { it.token.id }
        return proto.options.map { protoOption ->
            dbOptionsByToken[protoOption.token]?.localize(protoOption, adapter) ?: protoOption
        }
    }

    private fun getProductTaxonomyAttributeValues(
        wireAdapter: WireAdapter,
        sources: Set<ProductAttributeValueSource> = setOf(BRAND_TAG),
    ): List<ProductTaxonomyAttributeValues> {
        return getTaxonomyAttributeValues(includeDeleted = false)
            .filter { it.source in sources }
            .groupBy { it.taxonomyAttribute }
            .mapNotNull { (dbAttribute, dbProductTaxonomyAttributeValues) ->
                ProductTaxonomyAttributeValues(
                    attribute = dbAttribute.toProductTaxonomyAttribute(wireAdapter),
                    values = dbProductTaxonomyAttributeValues.map { wireAdapter.toWire(it) },
                )
            }
    }

    private fun toWireImpl(wireAdapter: WireAdapter, options: List<ProductOption>): Product {
        wireAdapter.validateContext()

        val dbLocalizedData = getLocalizedData(wireAdapter)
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
            machineTranslatedEnglishDescription = machineTranslatedEnglishDescription,
            newScore = newScore,
            makerBestSeller = makerBestSeller,
            makerRelativePosition = null,
            shortDescription = dbLocalizedData?.shortDescriptionTranslation?.text
                ?: shortDescription
                ?: dbLocalizedData?.descriptionTranslation?.text?.let { Descriptions.truncate(it, MAX_SHORT_DESCRIPTION_LENGTH) }
                ?: description?.let { Descriptions.truncate(it, MAX_SHORT_DESCRIPTION_LENGTH) },
            description = (dbLocalizedData?.descriptionTranslation?.text ?: description)?.let {
                Descriptions.truncate(it, MAX_PRODUCT_DESCRIPTION_LENGTH)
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

    constructor(
        token: Token<PRODUCT>,
        brand: DbCatalogBrand,
        name: String,
        idempotenceToken: String?,
        dbProductVariationMap: DbCatalogProductVariationMap,
    ) : this() {
        this.id = Id.generate()
        this.token = token
        this.brandToken = brand.token
        this.brand = brand
        this.name = name
        this.idempotenceToken = idempotenceToken

        this.catalogProductVariationMaps.clear()
        this.catalogProductVariationMaps.add(dbProductVariationMap)
    }

    override fun getEvent(wireAdapter: WireAdapter): ProductEvent {
        val sortedImages = getWiredSortedImages(wireAdapter)
        return ProductEvent(
            token = token,
            version = version,
            lifecycleState = states.lifecycleState,
            state = states.state,
            createdAt = createdAt,
            brandToken = brandToken,
            preorderable = orderability.isPreorderable,
            bestImage = getWiredBestImage(wireAdapter),
            score = newScore,
            makerBestSeller = makerBestSeller,
            taxonomyTypeToken = taxonomyTypeToken,
            name = getUntranslatedName(),
            nameLocalizableStringId = nameLocalizableStringId,
            description = description,
            descriptionLocalizableStringId = descriptionLocalizableStringId,
            machineTranslatedEnglishName = machineTranslatedEnglishName,
            machineTranslatedEnglishDescription = machineTranslatedEnglishDescription,
            madeInCountry = madeInCountry,
            hasActiveCustomizations = getActiveCustomizations().isNotEmpty(),
            firstPurchasableAt = firstPurchasableAt,
            backorderedUntilDate = states.backorderedUntilDate,
            expectedShipDate = orderability.expectedShipDate,
            expectedShipWindowDays = orderability.expectedShipWindowDays,
            minOrderQuantity = orderability.minOrderQuantity.quantity,
            perStyleMinOrderQuantity = orderability.perStyleMinOrderQuantity.quantity,
            unitMultiplier = orderability.unitMultiplier,
            allowSalesWhenOutOfStock = brandAvailability.allowSalesWhenOutOfStock,
            customizations = getCustomizationsIncludingInactive().map { customization ->
                ProductEvent.Customization(
                    token = customization.token,
                    type = customization.type,
                    required = customization.required,
                    minOrderQuantity = customization.minOrderQuantity.quantity,
                    additionalCharges = customization.additionalChargeAmounts.map { wireAdapter.toWire(it) },
                    active = customization.active,
                    allowedValueTokens = customization.allowedValues.map { it.token },
                    retailerInputMaxChars = customization.retailerInputMaxChars,
                    orderIndex = customization.orderIndex,
                    contentHash = customization.contentHash(),
                )
            },
            testerPrices = testerPrices.map { testerPrice ->
                ProductEvent.TesterPrice(
                    version = testerPrice.version,
                    country = testerPrice.country,
                    countryGroup = testerPrice.countryGroup?.toCountryGroup(),
                    testerPrice = moneyOf(testerPrice.amountMinor, testerPrice.currency),
                )
            },
            nonReturnableReason = nonReturnableReason,
            custom = isCustom,
            merchandisingType = merchandisingType,
            extraDataForCatalogSync = ProductEvent.ExtraDataForCatalogSync(
                idempotenceToken = idempotenceToken,
                shortDescription = shortDescription,
                shortDescriptionLocalizableStringId = shortDescriptionLocalizableStringId,
                testerPriceCents = testerPriceCents,
                ignoredNonReturnableReason = ignoredNonReturnableReason,
                nonResellableReason = nonResellableReason,
                keepActivePastOrderByDate = brandAvailability.keepActivePastOrderByDate,
                orderByDate = brandAvailability.orderByDate,
                deletedTesterPrices = allTesterPrices.asSequence()
                    .filter { it.deleted }
                    .map { testerPrice ->
                        ProductEvent.TesterPrice(
                            version = testerPrice.version,
                            country = testerPrice.country,
                            countryGroup = testerPrice.countryGroup?.toCountryGroup(),
                            testerPrice = moneyOf(testerPrice.amountMinor, testerPrice.currency),
                        )
                    }
                    .toList(),
                images = sortedImages,
                brandAvailability = brandAvailability.availability,
            ),
            images = sortedImages,
        )
    }

    @YawnEntity
    @Entity
    @Table(name = "products_localized_data")
    class DbLocalizedData() :
        DbLocalizedEntity(),
        PublishableEntity<ProductLocalizedDataEvent> {
        @javax.persistence.Id
        override lateinit var id: Id<DbLocalizedData>

        @Column
        @Version
        override var version: Long = 0

        @NotFound(action = NotFoundAction.IGNORE)
        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn(
            name = "productToken",
            referencedColumnName = "token",
            nullable = false,
            insertable = false,
            updatable = false,
        )
        var product: DbCatalogProduct? = null
            internal set(value) {
                requireNotNull(value)
                field = value
                productToken = value.token
            }

        val brandToken: Token<BRAND>
            get() = product.accessReplicatedAsNotNull().brandToken

        @Column(nullable = false, insertable = true, updatable = false)
        lateinit var productToken: Token<PRODUCT>
            protected set

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var nameTranslation: DbCatalogTranslation

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        var descriptionTranslation: DbCatalogTranslation? = null

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        var shortDescriptionTranslation: DbCatalogTranslation? = null

        override fun init(parent: DbLocalizableEntity<DbBaseLocalizedData>, localeKey: LocaleKey) {
            this.id = Id.generate()
            super.init(parent, localeKey)
        }

        fun productFromServiceEntity(): DbCatalogProduct? = product

        override fun getTargetLocales(): Set<LocaleKey>? = product?.getTargetLocales()

        constructor(
            product: DbCatalogProduct,
            nameTranslation: DbCatalogTranslation,
            localeKey: LocaleKey,
        ) : this() {
            this.id = Id.generate()
            this.product = product
            this.nameTranslation = nameTranslation
            this.setLocale(localeKey)
        }

        override fun getEvent(wireAdapter: WireAdapter): ProductLocalizedDataEvent {
            return ProductLocalizedDataEvent(
                version = version,
                localeKey = localeKey,
                parentToken = productToken,
                brandToken = brandToken,
                nameTranslation = nameTranslation.toTranslation(),
                descriptionTranslation = descriptionTranslation?.toTranslation(),
                shortDescriptionTranslation = shortDescriptionTranslation?.toTranslation(),
            )
        }
    }

    companion object {
        const val WIRE_CACHE_NAME = "wire-cache:catalogs:products"

        private val WIRE_CACHE_LEVELS = setOf(
            WireCache.Companion.CacheLevel.Redis,
            WireCache.Companion.CacheLevel.Dynamo,
            WireCache.Companion.CacheLevel.Rds,
        )

        val WIRE_CACHE_CONFIG = WireCacheConfig(
            name = WIRE_CACHE_NAME,
            size = 500_000L,
            dynamoTable = "catalogs_wire_cache_products",
            dynamoAverageTTL = Duration.ofDays(150),
            levels = WIRE_CACHE_LEVELS,
            isDynamoLocalizable = true,
        )

        fun WireCache.getProductsByTokens(
            localeKey: LocaleKey,
            productTokens: Iterable<Token<PRODUCT>>,
            useBestEffortLookup: Boolean = false,
        ): Map<Token<PRODUCT>, Product> {
            return getEntitiesBatchedToken(
                localeKey = localeKey,
                cacheName = WIRE_CACHE_NAME,
                entityClass = DbCatalogProduct::class.java,
                adapter = Product.ADAPTER,
                cacheKeys = productTokens,
                useBestEffortLookup = useBestEffortLookup,
            )
        }

        fun WireCache.getProductsByTokens(productTokens: Iterable<Token<PRODUCT>>): Map<Token<PRODUCT>, Product> {
            return getEntitiesBatchedToken(
                WIRE_CACHE_NAME,
                DbCatalogProduct::class.java,
                Product.ADAPTER,
                productTokens,
            )
        }
    }
}

/** Free-form number and text values have no value token, so their raw value is all that ties them to a row. */
private fun DbCatalogProductTaxonomyAttributeValue.isWiredAs(proto: ProductTaxonomyAttributeValue): Boolean {
    val valueToken = taxonomyAttributeValueToken
        ?: return proto.token == null && proto.intValue == intValue && proto.strValue == strValue
    return proto.token == valueToken.id
}
