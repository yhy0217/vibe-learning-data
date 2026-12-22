package com.faire.catalogs.persistence.entities

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap.VariationMapOutOfBandParentEntityBumpConfig.MapUniqueKey
import com.faire.catalogs.persistence.queries.ProductVariationMapQueries
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.catalogs.products.validation.service.ValidatedProductVariationMap
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.PublishableEntity
import com.faire.entity_version.child_entity.ExecuteParentUpdateOutOfBand
import com.faire.entity_version.child_entity.OutOfBandParentEntityBumpConfig
import com.faire.localization.DynamoLocalizableWriter
import com.faire.localization.LocaleKey
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.ReadSession
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.product.EntryName
import com.faire.product.ProductLocalizationKeyIndex
import com.faire.proto.data.ProductVariationMap
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.CascadeType
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.OrderBy
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_variation_maps")
@ExecuteParentUpdateOutOfBand
@LoggedEntity
class DbCatalogProductVariationMap :
    PublishableEntity<ProductVariationMapEvent>,
    DbTimestampedEntity,
    DynamoLocalizableWireable<ProductVariationMap>,
    DynamoLocalizableWriter,
    Wireable<ProductVariationMap>,
    SerializableForHibernateBugHHH7668 {
    @Column(insertable = true, updatable = false, nullable = false)
    override lateinit var id: Id<DbCatalogProductVariationMap>
        protected set

    @javax.persistence.Id
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(nullable = false, updatable = false, insertable = true)
    lateinit var brandToken: Token<BRAND>
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "token", referencedColumnName = "productToken", insertable = false, updatable = false)
    private val catalogProducts = mutableListOf<DbCatalogProduct>()

    val product: DbCatalogProduct?
        get() = catalogProducts.singleOrNull()

    @Column
    @Version
    override var version: Long = 0
        protected set

    @OneToMany(
        fetch = FetchType.EAGER,
        mappedBy = "productVariationMap",
        cascade = [CascadeType.ALL],
        orphanRemoval = true,
    )
    @OrderBy("LOWER(name)")
    var entries: MutableList<DbCatalogProductVariationMapEntry> = mutableListOf()
        protected set

    fun addAllEntries(toAdd: List<DbCatalogProductVariationMapEntry>): Boolean {
        val result = entries.addAll(toAdd)
        entries.sortBy { it.name }
        return result
    }

    fun removeAllEntries(toRemove: List<DbCatalogProductVariationMapEntry>): Boolean {
        val result = entries.removeAll(toRemove.toSet())
        entries.sortBy { it.name }
        return result
    }

    fun getSpecificEntryValue(entryName: String, value: String): DbCatalogProductVariationMapEntryValue? {
        val trimmedValue = value.trim()
        return entries.singleOrNull { it.name == EntryName(entryName) }
            ?.valueEntries
            ?.singleOrNull { it.value == trimmedValue }
    }

    override fun parentEntities(): List<DbEntity> = listOfNotNull(product)

    override fun rootEntityToken(): Token<*> = productToken

    override fun localize(proto: ProductVariationMap, adapter: WireAdapter): ProductVariationMap {
        return proto.copy(
            entries = entries.zip(proto.entries).map { (dbEntry, entryProto) ->
                dbEntry.localize(entryProto, adapter)
            },
        )
    }

    override fun toWire(wireAdapter: WireAdapter): ProductVariationMap {
        return ProductVariationMap(
            entries.map { entry ->
                wireAdapter.toWire(entry)
            },
        )
    }

    override fun getEvent(wireAdapter: WireAdapter): ProductVariationMapEvent {
        return ProductVariationMapEvent(
            productToken = productToken,
            brandToken = brandToken,
            version = version,
            entries = entries.map { it.getEntryEvent(wireAdapter) },
        )
    }

    internal fun toVariationOrderMap(): Map<EntryName, Int> {
        return entries.withIndex().associate { it.value.name to it.index }
    }

    internal constructor(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
    ) : super() {
        this.id = Id.generate()
        this.productToken = productToken
        this.brandToken = brandToken
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val entryFactory: DbCatalogProductVariationMapEntry.Factory,
    ) {
        fun create(
            session: WriteSession,
            productToken: Token<PRODUCT>,
            brandToken: Token<BRAND>,
            variationMap: ValidatedProductVariationMap,
            localeKey: LocaleKey,
        ): DbCatalogProductVariationMap {
            val dbVariationMap = session.save(DbCatalogProductVariationMap(productToken, brandToken))

            dbVariationMap.addAllEntries(
                variationMap.entries.map { entry ->
                    entryFactory.create(session, entry, dbVariationMap, localeKey)
                },
            )

            session.save(dbVariationMap)
            return dbVariationMap
        }
    }

    companion object {
        /** Localizes [proto]'s entries from the product's [index] by their names. */
        fun localizeWithIndex(
            proto: ProductVariationMap,
            adapter: WireAdapter,
            index: ProductLocalizationKeyIndex,
            dbVariationMap: () -> DbCatalogProductVariationMap?,
        ): ProductVariationMap {
            val dbEntriesByName by lazy {
                dbVariationMap()?.entries.orEmpty().associateBy { it.name.normalizedName }
            }
            return proto.copy(
                entries = proto.entries.map { entryProto ->
                    DbCatalogProductVariationMapEntry.localizeWithIndex(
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
        OutOfBandParentEntityBumpConfig.EntityAccessor<DbCatalogProductVariationMap, MapUniqueKey> {
        override fun getUniqueKey(entity: DbCatalogProductVariationMap): MapUniqueKey {
            return MapUniqueKey(entity.productToken)
        }

        override fun findEntity(session: ReadSession, key: MapUniqueKey): DbCatalogProductVariationMap? {
            return ProductVariationMapQueries.singleOrNullByProductToken(session, key.token)
        }

        override fun findEntityForUpdateNoWait(
            session: WriteSession,
            key: MapUniqueKey,
        ): DbCatalogProductVariationMap? {
            return ProductVariationMapQueries.singleOrNullByProductTokenForUpdateNoWait(session, key.token)
        }

        internal data class MapUniqueKey(val token: Token<PRODUCT>)
    }
}
