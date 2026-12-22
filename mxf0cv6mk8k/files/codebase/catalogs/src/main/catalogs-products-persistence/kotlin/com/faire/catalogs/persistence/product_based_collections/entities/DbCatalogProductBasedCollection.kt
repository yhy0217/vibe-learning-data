package com.faire.catalogs.persistence.product_based_collections.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionType
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_based_collections")
@TagProductArea(ProductArea.CORE_COLLECTIONS)
class DbCatalogProductBasedCollection :
    DbTimestampedEntity(),
    DbExposedEntity<PRODUCT_BASED_COLLECTION>,
    DbReplicatedEntity<ProductBasedCollectionEvent>,
    SerializableForHibernateBugHHH7668 {

    // DbEntity requires an id field, but moving forward we want to use tokens as PKs.
    @Transient
    override val id: Id<DbCatalogProductBasedCollection> = Id.of(0)

    @javax.persistence.Id
    override lateinit var token: Token<PRODUCT_BASED_COLLECTION>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column
    @Enumerated(EnumType.STRING)
    var type: ProductBasedCollectionType = ProductBasedCollectionType.COLLECTION

    @Column
    @Enumerated(EnumType.STRING)
    var state: ProductBasedCollectionState = ProductBasedCollectionState.DRAFT

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "collection")
    val items = mutableListOf<DbCatalogProductBasedCollectionItem>()

    @Column(name = "brand_token", nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    override fun initialize(session: WriteSession, event: ProductBasedCollectionEvent) {
        token = event.token
    }

    override fun sync(event: ProductBasedCollectionEvent) {
        sourceVersion = event.version
        type = event.type
        state = event.state
        brandToken = event.brandToken
    }

    override fun syncChildEntities(session: WriteSession, event: ProductBasedCollectionEvent) {
        super.syncChildEntities(session, event)
        syncItems(session, event)
        // 2024-11-12: There's currently no use case for promos in catalogs, which is why we don't sync them.
        session.update(this)
    }

    private fun syncItems(session: WriteSession, event: ProductBasedCollectionEvent) {
        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = items,
            createsAndUpdates = event.effectiveItems(),
            getUniqueIdentifierFromInput = { it.token },
            getUniqueIdentifierFromDbEntity = { it.token },
            createDbEntity = { eventItem ->
                val dbNewItem = DbCatalogProductBasedCollectionItem()
                dbNewItem.initialize(session, eventItem)
                dbNewItem.sync(session, this, eventItem)
                items.add(dbNewItem)
            },
            updateDbEntity = { item, eventItem ->
                item.sync(session, this, eventItem)
            },
            deleteDbEntity = { item ->
                session.delete(item)
                items.remove(item)
            },
            preCreateDbEntities = { session.flush() },
        )
    }
}
