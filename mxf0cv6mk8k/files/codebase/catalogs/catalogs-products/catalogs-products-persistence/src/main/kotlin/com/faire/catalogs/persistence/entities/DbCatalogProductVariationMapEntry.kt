package com.faire.catalogs.persistence.entities

import com.faire.catalogs.images.service.ImagesAccessor
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntry.VariationMapEntryOutOfBandParentEntityBumpConfig.EntryUniqueKey
import com.faire.catalogs.persistence.translations.entities.DbCatalogLocalizableEntity
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.catalogs.products.validation.service.ValidatedProductVariationMap
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.entity_version.child_entity.ExecuteParentUpdateOutOfBand
import com.faire.entity_version.child_entity.OutOfBandParentEntityBumpConfig
import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.DbLocalizableEntity
import com.faire.localization.DbLocalizedEntity
import com.faire.localization.DynamoLocalizableWriter
import com.faire.localization.IndexedDynamoLocalizable
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.LocalizationKeyIndexEntries
import com.faire.localization.Translation
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.product.EntryName
import com.faire.product.ProductLocalizationKeyIndex
import com.faire.product.ProductVariationMapDatabaseConstraints.ENTRY_NAME_MAX_LENGTH
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.yawn.YawnEntity
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.BatchSize
import javax.persistence.CascadeType
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.OrderBy
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_variation_map_entries")
@ExecuteParentUpdateOutOfBand
class DbCatalogProductVariationMapEntry :
    DbTimestampedEntity,
    SerializableForHibernateBugHHH7668,
    DbCatalogLocalizableEntity<DbCatalogProductVariationMapEntry.DbLocalizedData>,
    DynamoLocalizableWireable<ProductVariationMap.Entry>,
    DynamoLocalizableWriter,
    IndexedDynamoLocalizable,
    Wireable<ProductVariationMap.Entry> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductVariationMapEntry>
        protected set

    @Column(nullable = false, length = ENTRY_NAME_MAX_LENGTH)
    lateinit var name: EntryName

    @LocalizableStringIdField(
        sourceProperty = "name",
        field = LocalizableField.PRODUCT_VARIATION_MAP_ENTRIES__NAME,
    )
    @Column(nullable = true)
    var nameLocalizableStringId: LocalizableStringIdentifier? = null

    override fun rootEntityToken(): Token<*> = productToken

    override val localizationKey: String
        get() = ProductLocalizationKeyIndex.entryName(name.normalizedName).key

    override fun buildLocalizationKeyIndex(
        builder: LocalizationKeyIndexEntries.Builder,
    ): LocalizationKeyIndexEntries.Builder {
        return builder
            .add(this)
            .addAll(valueEntries)
    }

    val brandToken: Token<BRAND>
        get() = productVariationMap.brandToken

    fun createLocalizedData(
        session: WriteSession,
        localeKey: LocaleKey,
    ) {
        val dbLocalizedData = DbLocalizedData.create(
            session = session,
            mapEntry = this,
            localeKey = localeKey,
            nameTranslation = Translation.userProvided(text = name.normalizedName),
        )

        localizedData.add(dbLocalizedData)
    }

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var type: ProductVariationType
        internal set

    @Column(nullable = false)
    @Version
    override var version: Long = 0L
        protected set

    val values: List<String>
        get() = valueEntries.map { it.value }

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productVariationMapEntry", cascade = [CascadeType.ALL])
    @OrderBy("orderIndex")
    @BatchSize(size = 50)
    var valueEntries: MutableList<DbCatalogProductVariationMapEntryValue> = mutableListOf()
        protected set

    fun addValueEntries(session: WriteSession, values: List<DbCatalogProductVariationMapEntryValue>) {
        valueEntries.addAll(values)
    }

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "productToken",
        referencedColumnName = "productToken",
        nullable = false,
        insertable = true,
        updatable = false,
    )
    lateinit var productVariationMap: DbCatalogProductVariationMap
        protected set

    @Column(nullable = false, insertable = false, updatable = false)
    lateinit var productToken: Token<PRODUCT>

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productVariationMapEntry", orphanRemoval = true)
    override var localizedData = mutableListOf<DbLocalizedData>()
        protected set

    override fun toWire(wireAdapter: WireAdapter): ProductVariationMap.Entry {
        val localizedData = wireAdapter.getDataForLocale(this)
        val entryValues = valueEntries.map { wireAdapter.toWire(it) }

        return ProductVariationMap.Entry(
            name = localizedData?.nameTranslation?.text ?: name.normalizedName,
            values = entryValues.map { it.value_!! },
            type = type,
            entryValues = entryValues,
        )
    }

    fun getEntryEvent(wireAdapter: WireAdapter): ProductVariationMapEvent.Entry {
        return ProductVariationMapEvent.Entry(
            name = name.normalizedName,
            nameLocalizableStringId = nameLocalizableStringId,
            type = type,
            values = valueEntries.map { it.getValueEvent(wireAdapter) },
        )
    }

    override fun parentEntities(): List<DbEntity> = listOf(productVariationMap)

    override fun localize(proto: ProductVariationMap.Entry, adapter: WireAdapter): ProductVariationMap.Entry {
        val dbLocalizedData by lazy { adapter.getDataForLocale(this) }
        val localizedEntryValues = valueEntries.zip(proto.entryValues).map { (dbValue, valueProto) ->
            dbValue.localize(valueProto, adapter)
        }
        return proto.copy(
            name = adapter.localize(this, DbCatalogProductVariationMapEntry::name)?.ifEmpty { null }
                ?: dbLocalizedData?.nameTranslation?.text
                ?: proto.name,
            entryValues = localizedEntryValues,
            values = localizedEntryValues.mapNotNull { it.value_ },
        )
    }

    private constructor(
        dbProductVariationMap: DbCatalogProductVariationMap,
        name: EntryName,
        type: ProductVariationType,
    ) : super() {
        this.id = Id.generate()
        this.productVariationMap = dbProductVariationMap
        this.productToken = dbProductVariationMap.productToken
        this.name = name
        this.type = type
        this.nameLocalizableStringId = LocalizableStringIdentifier.generate()
    }

    /*
     * The localized data here is currently replicated via RPC rather than using events in
     * [BackendFetchVariationMapLocalizedJob] and [FetchVariationMapLocalizedDataJob].
     * These mechanisms will eventually be replaced pending upcoming improvements to translations
     */
    @YawnEntity
    @Entity
    @Table(name = "product_variation_map_entries_localized_data")
    @Suppress("EntityClassMustHaveVersionOrBeImmutable")
    class DbLocalizedData : DbLocalizedEntity() {
        @javax.persistence.Id
        override lateinit var id: Id<DbLocalizedData>
            protected set

        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var productVariationMapEntry: DbCatalogProductVariationMapEntry

        @Column(insertable = true, updatable = true, nullable = true)
        var brandToken: Token<BRAND>? = null
            protected set

        @Column(insertable = true, updatable = true, nullable = true)
        var productToken: Token<PRODUCT>? = null
            protected set

        @Column(insertable = true, updatable = true, nullable = true, length = ENTRY_NAME_MAX_LENGTH)
        var name: EntryName? = null
            protected set

        @OneToOne(fetch = FetchType.LAZY, cascade = [CascadeType.ALL])
        @JoinColumn
        lateinit var nameTranslation: DbCatalogTranslation

        override fun init(parent: DbLocalizableEntity<DbBaseLocalizedData>, localeKey: LocaleKey) {
            this.id = Id.generate()
            super.init(parent, localeKey)
        }

        companion object {

            fun create(
                session: WriteSession,
                mapEntry: DbCatalogProductVariationMapEntry,
                localeKey: LocaleKey,
                nameTranslation: Translation,
            ): DbLocalizedData {
                val dbLocalizedData = DbLocalizedData()
                dbLocalizedData.id = Id.generate()
                dbLocalizedData.productVariationMapEntry = mapEntry
                dbLocalizedData.brandToken = mapEntry.productVariationMap.brandToken
                dbLocalizedData.productToken = mapEntry.productToken
                dbLocalizedData.name = mapEntry.name
                dbLocalizedData.localeId = localeKey.toLocaleId()
                dbLocalizedData.country = localeKey.country
                dbLocalizedData.language = localeKey.language
                dbLocalizedData.nameTranslation = DbCatalogTranslation.createForEntity(
                    session = session,
                    localizableEntityKlass = DbCatalogProductVariationMapEntry::class,
                    localizableEntityId = mapEntry.id,
                    localizableEntityToken = null,
                    property = DbLocalizedData::nameTranslation,
                    localeKey = localeKey,
                    translation = nameTranslation,
                )
                return session.save(dbLocalizedData)
            }
        }
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val dbProductVariationMapEntryValueFactory: DbCatalogProductVariationMapEntryValue.Factory,
        private val imagesAccessor: ImagesAccessor,
    ) {
        fun create(
            session: WriteSession,
            entry: ValidatedProductVariationMap.Entry,
            map: DbCatalogProductVariationMap,
            localeKey: LocaleKey,
        ): DbCatalogProductVariationMapEntry {
            require(entry.values.isNotEmpty()) { "Product variation map entry values cannot be empty" }

            val dbEntry = session.save(
                DbCatalogProductVariationMapEntry(
                    dbProductVariationMap = map,
                    name = entry.name,
                    type = entry.type,
                ),
            )

            dbEntry.createLocalizedData(session, localeKey)
            dbEntry.addValueEntries(
                session,
                createEntryValues(session, dbEntry, entry, localeKey),
            )
            return dbEntry
        }

        fun addValues(
            session: WriteSession,
            dbEntry: DbCatalogProductVariationMapEntry,
            entry: ValidatedProductVariationMap.Entry,
            localeKey: LocaleKey,
        ) {
            val existingValuesByValue = dbEntry.valueEntries.associateBy { it.value }
            val newEntryValues = entry.values.filterNot { it.value in existingValuesByValue }
            val images = imagesAccessor.findImages(session, newEntryValues.mapNotNull { it.imageToken })
                .associateBy { it.token }
            val createdValues = entry.values.mapIndexedNotNull { index, entryValue ->
                val existingValue = existingValuesByValue[entryValue.value]
                if (existingValue != null) {
                    existingValue.updateOrderIndex(session, index)
                    null
                } else {
                    dbProductVariationMapEntryValueFactory.create(
                        session = session,
                        dbEntry = dbEntry,
                        value = entryValue.value,
                        dbImage = entryValue.imageToken?.let { images[it] },
                        orderIndex = index,
                        localeKey = localeKey,
                    )
                }
            }
            dbEntry.valueEntries.addAll(createdValues)
            dbEntry.valueEntries.sortBy { it.orderIndex }
            session.update(dbEntry)
        }

        private fun createEntryValues(
            session: WriteSession,
            dbEntry: DbCatalogProductVariationMapEntry,
            entry: ValidatedProductVariationMap.Entry,
            localeKey: LocaleKey,
        ): List<DbCatalogProductVariationMapEntryValue> {
            val images = imagesAccessor.findImages(session, entry.values.mapNotNull { it.imageToken })
                .associateBy { it.token }
            return entry.values.mapIndexed { index, entryValue ->
                dbProductVariationMapEntryValueFactory.create(
                    session = session,
                    dbEntry = dbEntry,
                    value = entryValue.value.trim(),
                    dbImage = entryValue.imageToken?.let { images[it] },
                    orderIndex = index,
                    localeKey = localeKey,
                )
            }
        }
    }

    companion object {
        /** Localizes [proto]'s name and values from the product's [index] by their names. */
        fun localizeWithIndex(
            proto: ProductVariationMap.Entry,
            adapter: WireAdapter,
            index: ProductLocalizationKeyIndex,
            dbEntry: () -> DbCatalogProductVariationMapEntry?,
        ): ProductVariationMap.Entry {
            val dbLocalizedData by lazy { dbEntry()?.let { adapter.getDataForLocale(it) } }
            val dbValuesByValue by lazy { dbEntry()?.valueEntries.orEmpty().associateBy { it.value } }
            val localizedEntryValues = proto.entryValues.map { valueProto ->
                DbCatalogProductVariationMapEntryValue.localizeWithIndex(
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
        OutOfBandParentEntityBumpConfig.EntityAccessor<DbCatalogProductVariationMapEntry, EntryUniqueKey> {
        override fun getUniqueKey(entity: DbCatalogProductVariationMapEntry): EntryUniqueKey {
            return EntryUniqueKey(entity.productToken, entity.name)
        }

        override fun findEntity(session: ReadSession, key: EntryUniqueKey): DbCatalogProductVariationMapEntry? {
            return byUniqueKey(session, key).uniqueResult()
        }

        override fun findEntityForUpdateNoWait(
            session: WriteSession,
            key: EntryUniqueKey,
        ): DbCatalogProductVariationMapEntry? {
            return byUniqueKey(session, key).forUpdateNoWait().uniqueResult()
        }

        private fun byUniqueKey(
            session: ReadSession,
            key: EntryUniqueKey,
        ): EntityYawnQueryBuilder<DbCatalogProductVariationMapEntry, *> {
            return session.createYawnCriteria(DbCatalogProductVariationMapEntryTable) { entries ->
                addEq(entries.productToken, key.token)
                addEq(entries.name, key.name)
            }
        }

        internal data class EntryUniqueKey(val token: Token<PRODUCT>, val name: EntryName)
    }
}
