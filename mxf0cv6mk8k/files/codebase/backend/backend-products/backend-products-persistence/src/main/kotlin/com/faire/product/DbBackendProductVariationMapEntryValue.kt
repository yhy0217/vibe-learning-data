// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbMigratingReplicatedEntity
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.DbImage
import com.faire.images.ImageQueries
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
import com.faire.localization.Translation
import com.faire.persistence.ChildEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DbImmutableDisplayableEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product.DbBackendProductVariationMapEntryValue.DbLocalizedData
import com.faire.product.ProductVariationMapDatabaseConstraints.VALUE_MAX_LENGTH
import com.faire.proto.data.ProductVariationMap
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.BatchSize
import javax.persistence.CascadeType
import javax.persistence.Column
import javax.persistence.Entity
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

@YawnEntity
@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
@Suppress("EntityClassMustHaveVersionOrBeImmutable")
@Entity(name = "product_variation_map_entry_values")
@Table(name = "product_variation_map_entry_values")
class DbBackendProductVariationMapEntryValue internal constructor() :
    DbBackendLocalizableEntity<DbLocalizedData>,
    ChildEntity,
    DbImmutableDisplayableEntity<DbImageEntity>,
    DynamoLocalizableWireable<ProductVariationMap.Entry.Value>,
    Wireable<ProductVariationMap.Entry.Value>,
    /**
     * This entity is actually replicated through [ProductVariationMapEvent] that's handled by
     * [DbBackendProductVariationMap.sync].
     * However, the implementation below is necessary to prevent requesting machine translations when replicating
     * localized data through the variation map fetch localized data job handler.
     */
    DbReplicatedEntity<ProductVariationMapEvent>,
    IndexedDynamoLocalizable {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBackendProductVariationMapEntryValue>
        protected set

    /**
     * Needed to satisfy inheritance of [DbMigratingReplicatedEntity]. See class doc for reasoning.
     */
    @Transient
    override var sourceVersion = 0L

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    lateinit var productVariationMapEntry: DbBackendProductVariationMapEntry
        protected set

    @Column(nullable = false, length = VALUE_MAX_LENGTH)
    lateinit var value: String
        protected set

    @LocalizableStringIdField(
        sourceProperty = "value",
        field = LocalizableField.PRODUCT_VARIATION_MAP_ENTRY_VALUES__VALUE,
    )
    @Column(nullable = true)
    var valueLocalizableStringId: LocalizableStringIdentifier? = null
        protected set

    @Column(nullable = false)
    var orderIndex: Int = 0
        protected set

    @Column
    lateinit var productVariationMapEntryName: EntryName
        internal set

    @Column
    lateinit var productToken: Token<PRODUCT>
        protected set

    override fun rootEntityToken(): Token<*> = productToken

    override val localizationKey: String
        get() = ProductLocalizationKeyIndex.entryValue(
            entryName = productVariationMapEntryName.normalizedName,
            value = value,
        ).key

    // `DbBackendProductVariationMap.sync` replaces these rows wholesale rather than updating them,
    // so the table carries no `@Version` column (see the class-level suppression). The listener
    // only stamps this onto published jobs to reject stale writes, which an immutable row cannot
    // produce. Computed rather than stored so Hibernate has no backing field to map.
    override val version: Long
        get() = 0L

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productVariationMapEntryValue", cascade = [CascadeType.ALL])
    @BatchSize(size = 100)
    override var localizedData: MutableList<DbLocalizedData> = mutableListOf()

    // Not implementing DbDisplayableEntity intentionally to avoid overhead. Images are only set when creating a
    // DbProductVariationMapEntryValue and therefore immutable w.r.t its parent entity (DbProductVariationMapEntryValue).
    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "product_variation_map_entry_value_images",
        joinColumns = [JoinColumn(name = "product_variation_map_entry_value_id")],
        inverseJoinColumns = [JoinColumn(name = "image_id")],
    )
    @BatchSize(size = 100)
    override var images = mutableSetOf<DbImage>()
        protected set

    /**
     * Needed to satisfy inheritance of [DbMigratingReplicatedEntity]. See class doc for reasoning.
     */
    override fun sync(event: ProductVariationMapEvent) {
        throw NotImplementedError("This method should not be called")
    }

    override fun initialize(session: WriteSession, event: ProductVariationMapEvent) = Unit

    constructor(
        dbEntry: DbBackendProductVariationMapEntry,
        value: String,
        orderIndex: Int,
        productToken: Token<PRODUCT>,
    ) : this() {
        require(value.length <= VALUE_MAX_LENGTH) {
            "DbProductVariationMapEntryValue.value must be at most $VALUE_MAX_LENGTH characters long"
        }
        this.productVariationMapEntry = dbEntry
        this.productVariationMapEntryName = dbEntry.name
        this.productToken = productToken
        this.value = value
        this.orderIndex = orderIndex
    }

    fun setImages(images: Collection<DbImage>) {
        require(images.size <= 1) { "A DbProductVariationMapEntryValue may only have one image" }
        this.images.clear()
        this.images.addAll(images)
    }

    override fun toWire(wireAdapter: WireAdapter): ProductVariationMap.Entry.Value {
        val localizedData = wireAdapter.getDataForLocale(this)
        return ProductVariationMap.Entry.Value(
            value_ = localizedData?.valueTranslation?.text ?: value,
            image = images.firstOrNull()?.let { wireAdapter.toWire(it) },
        )
    }

    override fun localize(
        proto: ProductVariationMap.Entry.Value,
        adapter: WireAdapter,
    ): ProductVariationMap.Entry.Value {
        val dbLocalizedData = adapter.getDataForLocale(this)
        return proto.copy(
            value_ = adapter.localize(this, DbBackendProductVariationMapEntryValue::value)?.ifEmpty { null }
                ?: dbLocalizedData?.valueTranslation?.text
                ?: proto.value_,
        )
    }

    override fun parentEntities(): List<DbEntity> = listOf(productVariationMapEntry)

    override fun toString(): String = "${javaClass.simpleName}{id=${if (::id.isInitialized) id else "<uninitialized>"}}"

    internal fun syncFromVariationMapEvent(session: WriteSession, value: ProductVariationMapEvent.Value, orderIndex: Int) {
        this.value = value.value
        this.valueLocalizableStringId = value.valueLocalizableStringId
        this.orderIndex = orderIndex
        // Sync the images. We can safely look up images because monolith is also the source of truth for images so if they
        // are in the event, then they must exist in catalogs, which in turn means they exist here.
        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = images,
            createsAndUpdates = value.images,
            getUniqueIdentifierFromInput = { it.token!!.toToken() },
            getUniqueIdentifierFromDbEntity = { it.token },
            createDbEntity = { eventImage -> images.add(ImageQueries.findByToken(session, eventImage.token!!.toToken())) },
            deleteDbEntity = { dbImage -> images.remove(dbImage) },
            updateDbEntity = { _, _ ->
                // keep image
            },
        )
    }

    /*
     * The localized data here is currently replicated via RPC rather than using events in
     * [BackendFetchVariationMapLocalizedJob].
     * These mechanisms will eventually be replaced pending upcoming improvements to translations
     */
    @YawnEntity
    @Entity(name = "product_variation_map_entry_values_localized_data")
    @Table(name = "product_variation_map_entry_values_localized_data")
    class DbLocalizedData : DbLocalizedEntity() {
        @javax.persistence.Id
        override lateinit var id: Id<DbLocalizedData>
            protected set

        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var productVariationMapEntryValue: DbBackendProductVariationMapEntryValue
            protected set

        @OneToOne(fetch = FetchType.LAZY, cascade = [CascadeType.ALL])
        @JoinColumn
        @BatchSize(size = 100)
        lateinit var valueTranslation: DbBackendTranslation
            protected set

        override fun init(parent: DbLocalizableEntity<DbBaseLocalizedData>, localeKey: LocaleKey) {
            this.id = Id.generate()
            super.init(parent, localeKey)
        }

        companion object {
            fun create(
                session: WriteSession,
                mapEntryValue: DbBackendProductVariationMapEntryValue,
                localeKey: LocaleKey,
                valueTranslation: Translation,
            ): DbLocalizedData {
                val dbLocalizedData = DbLocalizedData()
                dbLocalizedData.init(mapEntryValue, localeKey)
                dbLocalizedData.valueTranslation = DbBackendTranslation.createForEntity(
                    session = session,
                    localizableEntityKlass = DbBackendProductVariationMapEntryValue::class,
                    localizableEntityId = mapEntryValue.id,
                    property = DbLocalizedData::valueTranslation,
                    localeKey = localeKey,
                    translation = valueTranslation,
                )
                return session.save(dbLocalizedData)
            }
        }
    }

    companion object {
        /** Localizes [proto]'s value from the product's [index], within the entry named [entryName]. */
        fun localizeWithIndex(
            proto: ProductVariationMap.Entry.Value,
            entryName: String?,
            adapter: WireAdapter,
            index: ProductLocalizationKeyIndex,
            dbValue: () -> DbBackendProductVariationMapEntryValue?,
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
