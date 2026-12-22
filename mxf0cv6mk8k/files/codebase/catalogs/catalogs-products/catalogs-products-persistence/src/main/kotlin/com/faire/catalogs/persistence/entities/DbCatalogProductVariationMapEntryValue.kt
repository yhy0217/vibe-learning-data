package com.faire.catalogs.persistence.entities

import com.faire.catalogs.persistence.entities.asProductImageCandidates
import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage
import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage.Companion.asServiceEntity
import com.faire.catalogs.persistence.translations.entities.DbCatalogLocalizableEntity
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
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
import com.faire.localization.Translation
import com.faire.persistence.ChildEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DbImmutableDisplayableEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.product.EntryName
import com.faire.product.ProductLocalizationKeyIndex
import com.faire.product.ProductVariationDatabaseConstraints.VARIATION_VALUE_MAX_LENGTH
import com.faire.product.ProductVariationMapDatabaseConstraints.VALUE_MAX_LENGTH
import com.faire.proto.data.Image
import com.faire.proto.data.ProductVariationMap
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.CascadeType
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.JoinTable
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version
import com.faire.images.ProductImageOrderingAndSelection as ProductImages

@YawnEntity
@Entity
@Table(name = "product_variation_map_entry_values")
class DbCatalogProductVariationMapEntryValue :
    ChildEntity,
    DbCatalogLocalizableEntity<DbCatalogProductVariationMapEntryValue.DbLocalizedData>,
    DynamoLocalizableWireable<ProductVariationMap.Entry.Value>,
    DynamoLocalizableWriter,
    IndexedDynamoLocalizable,
    SerializableForHibernateBugHHH7668,
    // Not implementing DbDisplayableEntity intentionally to avoid overhead. Images are only set when creating a
    // DbProductVariationMapEntryValue and therefore immutable w.r.t its parent entity (DbProductVariationMapEntry).
    DbImmutableDisplayableEntity<DbCatalogImage>,
    Wireable<ProductVariationMap.Entry.Value> {

    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductVariationMapEntryValue>
        protected set

    @Column
    @Version
    override var version: Long = 0L
        protected set

    /**
     * This column is used for an index on product_variation_map_entry_values to help with the join from
     * DbCatalogProductOptionVariation.productVariationMapEntryValue.
     */
    @Column(nullable = false)
    lateinit var productVariationMapEntryName: EntryName

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "productToken",
        referencedColumnName = "productToken",
        nullable = false,
        insertable = true,
        updatable = false,
    )
    internal lateinit var productVariationMap: DbCatalogProductVariationMap

    @Column(nullable = false, insertable = false, updatable = false)
    lateinit var productToken: Token<PRODUCT>

    val brandToken: Token<BRAND>
        get() = productVariationMap.brandToken

    override fun rootEntityToken(): Token<*> = productToken

    override val localizationKey: String
        get() = ProductLocalizationKeyIndex.entryValue(
            entryName = productVariationMapEntryName.normalizedName,
            value = value,
        ).key

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false, insertable = true, updatable = false)
    lateinit var productVariationMapEntry: DbCatalogProductVariationMapEntry
        protected set

    @Column(length = VALUE_MAX_LENGTH, nullable = false)
    lateinit var value: String
        protected set

    @LocalizableStringIdField(
        sourceProperty = "value",
        field = LocalizableField.PRODUCT_VARIATION_MAP_ENTRY_VALUES__VALUE,
    )
    @Column(nullable = true)
    var valueLocalizableStringId: LocalizableStringIdentifier? = null

    @Column(nullable = false, insertable = true, updatable = true)
    var orderIndex: Int = 0
        protected set

    // Not implementing DbDisplayableEntity intentionally to avoid overhead. Images are only set when creating a
    // DbProductVariationMapEntryValue and therefore immutable w.r.t its parent entity (DbProductVariationMapEntry).
    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "product_variation_map_entry_value_image_joins",
        joinColumns = [JoinColumn(name = "product_variation_map_entry_value_id", referencedColumnName = "id")],
        inverseJoinColumns = [JoinColumn(name = "image_token", referencedColumnName = "token")],
    )
    override var images = mutableSetOf<DbCatalogImage>()
        protected set

    fun updateOrderIndex(session: WriteSession, orderIndex: Int) {
        if (this.orderIndex == orderIndex) return
        this.orderIndex = orderIndex
        session.update(this)
    }

    private fun setImages(images: Collection<DbCatalogImage>) {
        require(images.size <= 1) { "A DbProductVariationMapEntryValue may only have one image" }
        this.images.clear()
        this.images.addAll(images)
    }

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productVariationMapEntryValue", orphanRemoval = true)
    override var localizedData = mutableListOf<DbLocalizedData>()
        protected set

    fun createLocalizedData(
        session: WriteSession,
        localeKey: LocaleKey,
    ) {
        val dbLocalizedData = DbLocalizedData.create(
            session = session,
            mapEntryValue = this,
            localeKey = localeKey,
            valueTranslation = Translation.userProvided(text = value),
        )

        localizedData.add(dbLocalizedData)
    }

    private constructor(dbEntry: DbCatalogProductVariationMapEntry, value: String, orderIndex: Int) : super() {
        require(value.length <= VARIATION_VALUE_MAX_LENGTH) {
            "DbProductVariationMapEntryValue.value must be at most $VARIATION_VALUE_MAX_LENGTH characters long"
        }
        this.id = Id.generate()
        this.productVariationMapEntry = dbEntry
        this.productVariationMapEntryName = dbEntry.name
        this.productToken = dbEntry.productToken
        this.productVariationMap = dbEntry.productVariationMap
        this.value = value
        this.orderIndex = orderIndex
        this.valueLocalizableStringId = LocalizableStringIdentifier.generate()
    }

    fun getWiredImages(wireAdapter: WireAdapter): List<Image> {
        return ProductImages.orderImages(
            candidates = images.asProductImageCandidates(ProductImages.Relationship.VARIATION_VALUE),
            ordering = ProductImages.Ordering.PRODUCT_PROTO_IMAGE_LIST,
            imageView = ProductImageViews.dbImageEntity,
        ).map { image -> wireAdapter.toWire(image) }
    }

    internal fun getValueEvent(wireAdapter: WireAdapter): ProductVariationMapEvent.Value {
        return ProductVariationMapEvent.Value(
            value = value,
            valueLocalizableStringId = valueLocalizableStringId,
            orderIndex = orderIndex,
            images = getWiredImages(wireAdapter),
        )
    }

    override fun parentEntities(): List<DbEntity> = listOf(productVariationMapEntry)

    override fun localize(proto: ProductVariationMap.Entry.Value, adapter: WireAdapter): ProductVariationMap.Entry.Value {
        val dbLocalizedData by lazy { adapter.getDataForLocale(this) }
        return proto.copy(
            value_ = adapter.localize(this, DbCatalogProductVariationMapEntryValue::value)?.ifEmpty { null }
                ?: dbLocalizedData?.valueTranslation?.text
                ?: proto.value_,
        )
    }

    override fun toString(): String = "${javaClass.simpleName}{id=$id}"

    override fun toWire(wireAdapter: WireAdapter): ProductVariationMap.Entry.Value {
        val localizedData = wireAdapter.getDataForLocale(this)
        return ProductVariationMap.Entry.Value(
            value_ = localizedData?.valueTranslation?.text ?: value,
            image = ProductImages.selectImage(
                candidates = images.asProductImageCandidates(ProductImages.Relationship.VARIATION_VALUE),
                selection = ProductImages.Selection.VARIATION_SWATCH,
                imageView = ProductImageViews.dbImageEntity,
            )?.let { image -> wireAdapter.toWire(image) },
        )
    }

    /*
     * The localized data here is currently replicated via RPC rather than using events in
     * [BackendFetchVariationMapLocalizedJob] and [FetchVariationMapLocalizedDataJob].
     * These mechanisms will eventually be replaced pending upcoming improvements to translations
     */
    @YawnEntity
    @Suppress("EntityClassMustHaveVersionOrBeImmutable")
    @Entity
    @Table(name = "product_variation_map_entry_values_localized_data")
    class DbLocalizedData : DbLocalizedEntity() {
        @javax.persistence.Id
        override lateinit var id: Id<DbLocalizedData>
            protected set

        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var productVariationMapEntryValue: DbCatalogProductVariationMapEntryValue

        @OneToOne(fetch = FetchType.LAZY, cascade = [CascadeType.ALL])
        @JoinColumn
        lateinit var valueTranslation: DbCatalogTranslation

        override fun init(parent: DbLocalizableEntity<DbBaseLocalizedData>, localeKey: LocaleKey) {
            this.id = Id.generate()
            super.init(parent, localeKey)
        }

        companion object {

            fun create(
                session: WriteSession,
                mapEntryValue: DbCatalogProductVariationMapEntryValue,
                localeKey: LocaleKey,
                valueTranslation: Translation,
            ): DbLocalizedData {
                val dbLocalizedData = DbLocalizedData()
                dbLocalizedData.init(mapEntryValue, localeKey)
                dbLocalizedData.valueTranslation = DbCatalogTranslation.createForEntity(
                    session = session,
                    localizableEntityKlass = DbCatalogProductVariationMapEntryValue::class,
                    localizableEntityId = mapEntryValue.id,
                    localizableEntityToken = null,
                    property = DbLocalizedData::valueTranslation,
                    localeKey = localeKey,
                    translation = valueTranslation,
                )
                return session.save(dbLocalizedData)
            }
        }
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            dbEntry: DbCatalogProductVariationMapEntry,
            value: String,
            dbImage: DbImageEntity?,
            orderIndex: Int,
            localeKey: LocaleKey,
        ): DbCatalogProductVariationMapEntryValue {
            val dbValue = session.save(
                DbCatalogProductVariationMapEntryValue(
                    dbEntry = dbEntry,
                    value = value,
                    orderIndex = orderIndex,
                ),
            )
            dbValue.setImages(setOfNotNull(dbImage?.asServiceEntity()))
            dbValue.createLocalizedData(session, localeKey)
            return dbValue
        }
    }

    companion object {
        /** Localizes [proto]'s value from the product's [index], within the entry named [entryName]. */
        fun localizeWithIndex(
            proto: ProductVariationMap.Entry.Value,
            entryName: String?,
            adapter: WireAdapter,
            index: ProductLocalizationKeyIndex,
            dbValue: () -> DbCatalogProductVariationMapEntryValue?,
        ): ProductVariationMap.Entry.Value {
            val dbLocalizedData by lazy { dbValue()?.let { adapter.getDataForLocale(it) } }
            val value = proto.value_
            val indexedValue = if (entryName != null && value != null) {
                adapter.localizeFieldByIndex(
                    index = index,
                    key = ProductLocalizationKeyIndex.entryValue(entryName = entryName, value = value),
                )
            } else {
                null
            }
            return proto.copy(
                value_ = indexedValue
                    ?.ifEmpty { null }
                    ?: dbLocalizedData?.valueTranslation?.text
                    ?: proto.value_,
            )
        }
    }
}
