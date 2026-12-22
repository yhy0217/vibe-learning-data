// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbMigratingReplicatedEntity
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.entity_version.child_entity.ExecuteParentUpdateOutOfBand
import com.faire.entity_version.child_entity.OutOfBandParentEntityBumpConfig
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
import com.faire.localization.LocalizationKeyIndexEntries
import com.faire.localization.Translation
import com.faire.orders.DbOrderProductVariationMapEntry
import com.faire.persistence.DbEntity
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.product.DbBackendProductVariationMapEntry.VariationMapEntryOutOfBandParentEntityBumpConfig.EntryUniqueKey
import com.faire.product.ProductVariationMapDatabaseConstraints.ENTRY_NAME_MAX_LENGTH
import com.faire.proto.data.ProductVariationMap.Entry
import com.faire.proto.data.ProductVariationType
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.BatchSize
import javax.persistence.CascadeType
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.OrderBy
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
@Entity(name = "product_variation_map_entries")
@Table(name = "product_variation_map_entries")
@ExecuteParentUpdateOutOfBand
class DbBackendProductVariationMapEntry internal constructor() :
    DbTimestampedEntity(),
    DbEntity,
    DbBackendLocalizableEntity<DbBackendProductVariationMapEntry.DbLocalizedData>,
    /**
     * This entity is actually replicated through [ProductVariationMapEvent] that's handled by
     * [DbBackendProductVariationMap.sync].
     * However, the implementation below is necessary to prevent requesting machine translations when replicating
     * localized data through the variation map fetch localized data job handler.
     */
    DbReplicatedEntity<ProductVariationMapEvent>,
    DbOrderProductVariationMapEntry,
    DynamoLocalizableWireable<Entry>,
    Wireable<Entry>,
    IndexedDynamoLocalizable {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBackendProductVariationMapEntry>
        protected set

    @Column(nullable = false, length = ENTRY_NAME_MAX_LENGTH)
    override lateinit var name: EntryName
        internal set

    @LocalizableStringIdField(
        sourceProperty = "name",
        field = LocalizableField.PRODUCT_VARIATION_MAP_ENTRIES__NAME,
    )
    @Column(nullable = true)
    var nameLocalizableStringId: LocalizableStringIdentifier? = null
        internal set

    // No denormalized product token on this table; the parent map is already loaded whenever the
    // entry is wired, so the hop stays within the session.
    override fun rootEntityToken(): Token<*> = productVariationMap.productToken

    override val localizationKey: String
        get() = ProductLocalizationKeyIndex.entryName(name.normalizedName).key

    override fun buildLocalizationKeyIndex(
        builder: LocalizationKeyIndexEntries.Builder,
    ): LocalizationKeyIndexEntries.Builder {
        return builder
            .add(this)
            .addAll(valueEntries)
    }

    @Column
    @Version
    override var version: Long = 0
        protected set

    /**
     * Needed to satisfy inheritance of [DbMigratingReplicatedEntity]. See [DbBackendProductVariationMapEntryValue] for reasoning.
     */
    @Transient
    override var sourceVersion = 0L

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    override lateinit var type: ProductVariationType
        internal set

    @Column(name = "product_variation_map_id", nullable = false)
    lateinit var productVariationMapId: Id<DbBackendProductVariationMap>
        protected set

    override val values: List<String>
        get() = valueEntries.map { it.value }

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productVariationMapEntry", cascade = [CascadeType.ALL])
    @OrderBy(value = "orderIndex")
    @BatchSize(size = 100)
    var valueEntries: MutableList<DbBackendProductVariationMapEntryValue> = mutableListOf()
        protected set

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productVariationMapEntry", cascade = [CascadeType.ALL])
    @BatchSize(size = 100)
    override var localizedData: MutableList<DbLocalizedData> = mutableListOf()

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(insertable = false, updatable = false)
    lateinit var productVariationMap: DbBackendProductVariationMap
        protected set

    val brandToken: Token<BRAND>
        get() = productVariationMap.brandToken

    /**
     * This entity is actually replicated through [ProductVariationMapEvent] that's handled by
     * [DbBackendProductVariationMap.sync].
     * However, the implementation below is necessary to prevent requesting machine translations when replicating
     * localized data through the variation map fetch localized data job handler.
     */
    override fun sync(event: ProductVariationMapEvent) {
        // Entry synchronization is handled by the parent DbBackendProductVariationMap
    }

    override fun initialize(session: WriteSession, event: ProductVariationMapEvent) = Unit

    fun syncValues(
        session: WriteSession,
        values: List<ProductVariationMapEvent.Value>,
        productToken: Token<PRODUCT>,
    ) {
        val valueOrdering = values.associate { it.value to it.orderIndex }

        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = valueEntries,
            createsAndUpdates = values,
            getUniqueIdentifierFromInput = { it.value },
            getUniqueIdentifierFromDbEntity = { it.value },
            createDbEntity = { value ->
                val orderIndex = valueOrdering.getValue(value.value)
                val dbValue = session.save(
                    DbBackendProductVariationMapEntryValue(
                        this,
                        value.value,
                        orderIndex,
                        productToken,
                    ),
                )
                dbValue.syncFromVariationMapEvent(session, value, orderIndex)
                valueEntries.add(dbValue)
            },
            updateDbEntity = { dbValue, value ->
                dbValue.productVariationMapEntryName = name
                dbValue.syncFromVariationMapEvent(session, value, valueOrdering.getValue(value.value))
            },
            deleteDbEntity = { dbValue ->
                session.delete(dbValue)
                valueEntries.remove(dbValue)
            },
        )

        valueEntries.sortedBy { it.orderIndex }
    }

    constructor(
        dbProductVariationMap: DbBackendProductVariationMap,
        name: EntryName,
        type: ProductVariationType,
    ) : this() {
        this.productVariationMap = dbProductVariationMap
        this.productVariationMapId = dbProductVariationMap.id
        this.name = name
        this.type = type
    }

    override fun parentEntities(): List<DbEntity> = listOf(productVariationMap)

    /*
     * The localized data here is currently replicated via RPC rather than using events in
     * [BackendFetchVariationMapLocalizedJob].
     * These mechanisms will eventually be replaced pending upcoming improvements to translations
     */
    @YawnEntity
    @Entity(name = "product_variation_map_entries_localized_data")
    @Table(name = "product_variation_map_entries_localized_data")
    @Suppress("EntityClassMustHaveVersionOrBeImmutable")
    class DbLocalizedData : DbLocalizedEntity() {
        @javax.persistence.Id
        override lateinit var id: Id<DbLocalizedData>
            protected set

        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var productVariationMapEntry: DbBackendProductVariationMapEntry
            protected set

        @OneToOne(fetch = FetchType.LAZY, cascade = [CascadeType.ALL])
        @JoinColumn
        @BatchSize(size = 100)
        lateinit var nameTranslation: DbBackendTranslation
            protected set

        override fun init(parent: DbLocalizableEntity<DbBaseLocalizedData>, localeKey: LocaleKey) {
            this.id = Id.generate()
            super.init(parent, localeKey)
        }

        companion object {
            fun create(
                session: WriteSession,
                mapEntry: DbBackendProductVariationMapEntry,
                localeKey: LocaleKey,
                nameTranslation: Translation,
            ): DbLocalizedData {
                val dbLocalizedData = DbLocalizedData()
                dbLocalizedData.init(mapEntry, localeKey)
                dbLocalizedData.nameTranslation = DbBackendTranslation.createForEntity(
                    session = session,
                    localizableEntityKlass = DbBackendProductVariationMapEntry::class,
                    localizableEntityId = mapEntry.id,
                    property = DbLocalizedData::nameTranslation,
                    localeKey = localeKey,
                    translation = nameTranslation,
                )
                return session.save(dbLocalizedData)
            }
        }
    }

    override fun toWire(wireAdapter: WireAdapter): Entry {
        val localizedData = wireAdapter.getDataForLocale(this)
        val entryValues = valueEntries.map { wireAdapter.toWire(it) }

        return Entry(
            name = localizedData?.nameTranslation?.text ?: name.normalizedName,
            values = entryValues.map { it.value_!! },
            type = type,
            entryValues = entryValues,
        )
    }

    override fun localize(proto: Entry, adapter: WireAdapter): Entry {
        val dbLocalizedData = adapter.getDataForLocale(this)
        val localizedEntryValues = valueEntries.zip(proto.entryValues).map { (dbValue, valueProto) ->
            dbValue.localize(valueProto, adapter)
        }
        return proto.copy(
            name = adapter.localize(this, DbBackendProductVariationMapEntry::name)?.ifEmpty { null }
                ?: dbLocalizedData?.nameTranslation?.text
                ?: proto.name,
            entryValues = localizedEntryValues,
            values = localizedEntryValues.mapNotNull { it.value_ },
        )
    }

    companion object {
        /** Localizes [proto]'s name and values from the product's [index] by their names. */
        fun localizeWithIndex(
            proto: Entry,
            adapter: WireAdapter,
            index: ProductLocalizationKeyIndex,
            dbEntry: () -> DbBackendProductVariationMapEntry?,
        ): Entry {
            val dbLocalizedData by lazy { dbEntry()?.let { adapter.getDataForLocale(it) } }
            val dbValuesByValue by lazy { dbEntry()?.valueEntries.orEmpty().associateBy { it.value } }
            val localizedEntryValues = proto.entryValues.map { valueProto ->
                DbBackendProductVariationMapEntryValue.localizeWithIndex(
                    proto = valueProto,
                    entryName = proto.name,
                    adapter = adapter,
                    index = index,
                    dbValue = { valueProto.value_?.let { dbValuesByValue[it] } },
                )
            }
            return proto.copy(
                name = proto.name
                    ?.let { adapter.localizeFieldByIndex(index, ProductLocalizationKeyIndex.entryName(it)) }
                    ?.ifEmpty { null }
                    ?: dbLocalizedData?.nameTranslation?.text
                    ?: proto.name,
                entryValues = localizedEntryValues,
                values = localizedEntryValues.mapNotNull { it.value_ },
            )
        }
    }

    internal object VariationMapEntryOutOfBandParentEntityBumpConfig :
        OutOfBandParentEntityBumpConfig.EntityAccessor<DbBackendProductVariationMapEntry, EntryUniqueKey> {
        override val alternateAliases = setOf("mutable_product_variation_map_entries")

        override fun getUniqueKey(entity: DbBackendProductVariationMapEntry): EntryUniqueKey {
            return EntryUniqueKey(entity.productVariationMap.productToken, entity.name)
        }

        override fun findEntity(session: ReadSession, key: EntryUniqueKey): DbBackendProductVariationMapEntry? {
            return session.createYawnCriteria(DbBackendProductVariationMapEntryTable) { entries ->
                val productVariationMaps = join(entries.productVariationMap)
                addEq(productVariationMaps.productToken, key.token)
                addEq(entries.name, key.name)
            }.uniqueResult()
        }

        internal data class EntryUniqueKey(val token: Token<PRODUCT>, val name: EntryName)
    }
}
