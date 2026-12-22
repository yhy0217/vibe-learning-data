package com.faire.layout.persistence

import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.product.EntryName
import com.faire.proto.data.ProductVariationMap
import com.faire.yawn.YawnEntity
import javax.persistence.CascadeType
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.OrderBy
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_variation_maps")
internal class DbLayoutProductVariationMap :
    DbTimestampedEntity(),
    DbReplicatedEntity<ProductVariationMapEvent>,
    Wireable<ProductVariationMap> {
    @javax.persistence.Id
    @Column(name = "product_token", nullable = false)
    lateinit var productToken: Token<PRODUCT>

    @Transient
    override val id: Id<DbLayoutProductVariationMap> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    lateinit var brandToken: Token<BRAND>

    @OneToMany(fetch = FetchType.LAZY, cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(
        name = "product_token",
        referencedColumnName = "product_token",
        insertable = false,
        updatable = false,
        nullable = false,
    )
    @OrderBy("LOWER(name)")
    var entries: MutableList<DbLayoutProductVariationMapEntry> = mutableListOf()
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "token",
        referencedColumnName = "product_token",
        insertable = false,
        updatable = false,
        nullable = false,
    )
    private val products = mutableListOf<DbProduct>()

    val product: DbProduct?
        get() = products.singleOrNull()

    override fun toWire(wireAdapter: WireAdapter): ProductVariationMap {
        return ProductVariationMap(
            entries.map { entry ->
                wireAdapter.toWire(entry)
            },
        )
    }

    override fun sync(event: ProductVariationMapEvent) {
        sourceVersion = event.version
        brandToken = event.brandToken
    }

    override fun parentEntities(): List<DbEntity>? {
        return listOfNotNull(product)
    }

    override fun getParentEntities(session: ReadSession): List<DbEntity> {
        if (product != null) return listOf(product!!)
        val resolved = ProductsQueries.singleOrNullByTokenForUpdate(session, productToken)
            ?: throw IllegalStateException("Parent DbProduct $productToken not found for DbLayoutProductVariationMap")
        return listOf(resolved)
    }

    override fun syncChildEntities(session: WriteSession, event: ProductVariationMapEvent) {
        val currentProductVariationMap = this

        if (product == null) {
            val dbProduct = ProductsQueries.findByTokenOrNull(session, productToken)
            if (dbProduct != null) {
                products.add(dbProduct)
            }
        }

        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = entries,
            createsAndUpdates = event.entries,
            getUniqueIdentifierFromInput = { EntryName(it.name) },
            getUniqueIdentifierFromDbEntity = { it.cid.name },
            createDbEntity = { entry ->
                val dbEntry = DbLayoutProductVariationMapEntry(currentProductVariationMap.productToken, entry)
                session.save(dbEntry)

                dbEntry.syncValues(session, entry.values)
                entries.add(dbEntry)
            },
            updateDbEntity = { dbEntry, entry ->
                val newName = EntryName(entry.name)

                // If the name changed (even just case), we need to delete and recreate the entry
                // because the name is part of the composite ID and cannot be updated in Hibernate
                if (dbEntry.cid.name.normalizedName != newName.normalizedName) {
                    // Delete the old entry (this will cascade delete children)
                    dbEntry.syncValues(session, listOf())
                    session.delete(dbEntry)
                    entries.remove(dbEntry)

                    // Create a new entry with the new name
                    val newDbEntry = DbLayoutProductVariationMapEntry(currentProductVariationMap.productToken, entry)
                    session.save(newDbEntry)
                    newDbEntry.syncValues(session, entry.values)
                    entries.add(newDbEntry)
                } else {
                    // Just update type and values if name is the same
                    dbEntry.type = entry.type
                    dbEntry.nameLocalizableStringId = entry.nameLocalizableStringId
                    dbEntry.syncValues(session, entry.values)
                }
            },
            deleteDbEntity = { dbEntry ->
                dbEntry.syncValues(session, listOf())
                session.delete(dbEntry)
                entries.remove(dbEntry)
            },
        )

        entries.sortBy { it.cid.name }
    }

    override fun initialize(session: WriteSession, event: ProductVariationMapEvent) {
        productToken = event.productToken
    }

    fun getSpecificEntry(entryName: String): DbLayoutProductVariationMapEntry? {
        return entries.singleOrNull { it.cid.name == EntryName(entryName) }
    }
}
