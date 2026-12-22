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
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.entity_version.child_entity.ExecuteParentUpdateOutOfBand
import com.faire.entity_version.child_entity.OutOfBandParentEntityBumpConfig
import com.faire.orders.DbOrderProductVariationMap
import com.faire.persistence.DbEntity
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.product.DbBackendProductVariationMap.VariationMapOutOfBandParentEntityBumpConfig.MapUniqueKey
import com.faire.product.references.DbProductReference
import com.faire.proto.data.ProductVariationMap
import com.faire.yawn.YawnEntity
import javax.persistence.CascadeType
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.OrderBy
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.PRODUCTS)
@Entity(name = "product_variation_maps")
@Table(name = "product_variation_maps")
@LoggedEntity
@ExecuteParentUpdateOutOfBand
class DbBackendProductVariationMap() :
    DbTimestampedEntity(),
    DbEntity,
    DynamoLocalizableWireable<ProductVariationMap>,
    Wireable<ProductVariationMap>,
    DbReplicatedEntity<ProductVariationMapEvent>,
    DbOrderProductVariationMap {

    override fun sync(event: ProductVariationMapEvent) {
        productToken = event.productToken
        brandToken = event.brandToken
    }

    override fun initialize(session: WriteSession, event: ProductVariationMapEvent) = Unit

    override fun syncChildEntities(session: WriteSession, event: ProductVariationMapEvent) {
        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = entries,
            createsAndUpdates = event.entries,
            getUniqueIdentifierFromInput = { EntryName(it.name) },
            getUniqueIdentifierFromDbEntity = { it.name },
            createDbEntity = { entry ->
                val dbEntry = session.save(
                    DbBackendProductVariationMapEntry(
                        dbProductVariationMap = this,
                        name = EntryName(entry.name),
                        type = entry.type,
                    ),
                )
                dbEntry.nameLocalizableStringId = entry.nameLocalizableStringId
                dbEntry.syncValues(session, entry.values, event.productToken)
                entries.add(dbEntry)
            },
            updateDbEntity = { dbEntry, entry ->
                dbEntry.name = EntryName(entry.name)
                dbEntry.type = entry.type
                dbEntry.nameLocalizableStringId = entry.nameLocalizableStringId
                dbEntry.syncValues(session, entry.values, event.productToken)
            },
            deleteDbEntity = { dbEntry ->
                dbEntry.syncValues(session, listOf(), event.productToken)
                session.delete(dbEntry)
                entries.remove(dbEntry)
            },
        )
    }

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBackendProductVariationMap>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "token", referencedColumnName = "productToken", insertable = false, updatable = false)
    private var products = mutableListOf<DbProductReference>()

    val product: DbProductReference?
        get() = products.singleOrNull()

    @Column
    lateinit var productToken: Token<PRODUCT>
        protected set

    override fun rootEntityToken(): Token<*> = productToken

    @Column(nullable = false, updatable = false, insertable = true)
    lateinit var brandToken: Token<BRAND>
        protected set

    @OneToMany(
        mappedBy = "productVariationMapId",
        fetch = FetchType.EAGER,
        cascade = [CascadeType.ALL],
        orphanRemoval = true,
    )
    @OrderBy("name")
    override var entries: MutableList<DbBackendProductVariationMapEntry> = mutableListOf()
        protected set

    fun getSpecificEntryValue(entryName: String, value: String): DbBackendProductVariationMapEntryValue? {
        val trimmedValue = value.trim()
        return entries.singleOrNull { it.name == EntryName(entryName) }
            ?.valueEntries
            ?.singleOrNull { it.value == trimmedValue }
    }

    override fun parentEntities(): List<DbEntity> = listOfNotNull(product)

    override fun toWire(wireAdapter: WireAdapter): ProductVariationMap {
        return ProductVariationMap(
            entries.map { entry ->
                wireAdapter.toWire(entry)
            },
        )
    }

    /**
     * Carries no localizable text of its own; exists only to push [localize] down to the entries.
     */
    override fun localize(proto: ProductVariationMap, adapter: WireAdapter): ProductVariationMap {
        return proto.copy(
            entries = entries.zip(proto.entries).map { (dbEntry, entryProto) ->
                dbEntry.localize(entryProto, adapter)
            },
        )
    }

    override fun toVariationOrderMap(): Map<EntryName, Int> {
        return entries.withIndex().associate { it.value.name to it.index }
    }

    constructor(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
    ) : this() {
        this.productToken = productToken
        this.brandToken = brandToken
    }

    companion object {
        /** Localizes [proto]'s entries from the product's [index] by their names. */
        fun localizeWithIndex(
            proto: ProductVariationMap,
            adapter: WireAdapter,
            index: ProductLocalizationKeyIndex,
            dbVariationMap: () -> DbBackendProductVariationMap?,
        ): ProductVariationMap {
            val dbEntriesByName by lazy {
                dbVariationMap()?.entries.orEmpty().associateBy { it.name.normalizedName }
            }
            return proto.copy(
                entries = proto.entries.map { entryProto ->
                    DbBackendProductVariationMapEntry.localizeWithIndex(
                        proto = entryProto,
                        adapter = adapter,
                        index = index,
                        dbEntry = { entryProto.name?.let { dbEntriesByName[it] } },
                    )
                },
            )
        }
    }

    internal object VariationMapOutOfBandParentEntityBumpConfig :
        OutOfBandParentEntityBumpConfig.EntityAccessor<DbBackendProductVariationMap, MapUniqueKey> {
        override val alternateAliases = setOf("mutable_product_variation_maps")

        override fun getUniqueKey(entity: DbBackendProductVariationMap): MapUniqueKey {
            return MapUniqueKey(entity.productToken)
        }

        override fun findEntity(session: ReadSession, key: MapUniqueKey): DbBackendProductVariationMap? {
            return session.createYawnCriteria(DbBackendProductVariationMapTable) { variationMaps ->
                addEq(variationMaps.productToken, key.token)
            }.uniqueResult()
        }

        internal data class MapUniqueKey(val token: Token<PRODUCT>)
    }
}
