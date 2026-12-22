package com.faire.layout.persistence

import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.layout.persistence.DbLayoutProductVariationMapEntry.LayoutProductVariationMapEntryId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.LocalizableStringIdentifierConverter
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product.EntryName
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Convert
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.JoinColumns
import javax.persistence.OneToMany
import javax.persistence.OrderBy
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_variation_map_entries")
internal class DbLayoutProductVariationMapEntry() :
    DbTimestampedEntity(),
    DbEntity,
    Wireable<ProductVariationMap.Entry>,
    DbCompositeKeyEntity<LayoutProductVariationMapEntryId, DbLayoutProductVariationMapEntry> {
    @Embeddable
    data class LayoutProductVariationMapEntryId(
        @Column(name = "product_token", nullable = false)
        var productToken: Token<PRODUCT>,

        @Column(nullable = false)
        var name: EntryName,
    ) : CompositeId<DbLayoutProductVariationMapEntry> {
        override val id: Id<DbLayoutProductVariationMapEntry>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: LayoutProductVariationMapEntryId
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var type: ProductVariationType
        internal set

    @Convert(converter = LocalizableStringIdentifierConverter::class)
    @Column(nullable = true)
    var nameLocalizableStringId: LocalizableStringIdentifier? = null
        internal set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumns(
        JoinColumn(
            name = "product_token",
            referencedColumnName = "product_token",
            updatable = false,
            insertable = false,
            nullable = false,
        ),
        JoinColumn(
            name = "productVariationMapEntryName",
            referencedColumnName = "name",
            updatable = false,
            insertable = false,
            nullable = false,
        ),
    )
    @OrderBy("orderIndex")
    var valueEntries: MutableList<DbLayoutProductVariationMapEntryValue> = mutableListOf()
        protected set

    val values: List<String>
        get() = valueEntries.map { it.cid.value }

    constructor(
        productToken: Token<PRODUCT>,
        entry: ProductVariationMapEvent.Entry,
    ) : this() {
        this.cid = LayoutProductVariationMapEntryId(
            productToken = productToken,
            name = EntryName(entry.name),
        )
        this.type = entry.type
        this.nameLocalizableStringId = entry.nameLocalizableStringId
    }

    override fun toWire(wireAdapter: WireAdapter): ProductVariationMap.Entry {
        val entryValues = valueEntries.map { wireAdapter.toWire(it) }

        return ProductVariationMap.Entry(
            name = cid.name.normalizedName,
            values = entryValues.map { it.value_!! },
            type = type,
            entryValues = entryValues,
        )
    }

    fun syncValues(session: WriteSession, values: List<ProductVariationMapEvent.Value>) {
        val currentProductVariationMapEntry = this

        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = valueEntries,
            createsAndUpdates = values,
            getUniqueIdentifierFromInput = { it.value },
            getUniqueIdentifierFromDbEntity = { it.cid.value },
            createDbEntity = { valueInput ->
                val dbValue = DbLayoutProductVariationMapEntryValue(
                    productVariationMapEntry = currentProductVariationMapEntry,
                    value = valueInput.value,
                    orderIndex = valueInput.orderIndex,
                )
                dbValue.valueLocalizableStringId = valueInput.valueLocalizableStringId
                session.save(dbValue)

                dbValue.syncImage(session, valueInput.images.firstOrNull())

                valueEntries.add(dbValue)
            },
            updateDbEntity = { dbValue, valueInput ->
                dbValue.cid.value = valueInput.value
                dbValue.orderIndex = valueInput.orderIndex
                dbValue.valueLocalizableStringId = valueInput.valueLocalizableStringId
                session.update(dbValue)

                dbValue.syncImage(session, valueInput.images.firstOrNull())
            },
            deleteDbEntity = { dbValue ->
                dbValue.syncImage(session, image = null)
                session.delete(dbValue)
                valueEntries.remove(dbValue)
            },
        )
    }
}
