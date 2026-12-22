package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionType
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@LoggedEntity
@Entity
@Table(name = "product_based_collections")
@IdClass(DbProductBasedCollection.PrimaryKey::class)
internal class DbProductBasedCollection internal constructor() :
    DbReplicatedEntity<ProductBasedCollectionEvent>,
    DbExposedEntity<PRODUCT_BASED_COLLECTION> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbProductBasedCollection> {
        @Column(name = "token")
        private lateinit var token: Token<PRODUCT_BASED_COLLECTION>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT_BASED_COLLECTION>
        protected set

    @Transient
    override val id: Id<DbProductBasedCollection> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var type: ProductBasedCollectionType
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var state: ProductBasedCollectionState
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_based_collection_token")
    val items = mutableListOf<DbProductBasedCollectionItem>()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_based_collection_token")
    val promos = mutableListOf<DbProductBasedCollectionPromo>()

    @Column(updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>

    override fun sync(event: ProductBasedCollectionEvent) {
        token = event.token
        sourceVersion = event.version
        type = event.type
        state = event.state
        brandToken = event.brandToken
    }

    override fun syncChildEntities(session: WriteSession, event: ProductBasedCollectionEvent) {
        syncItems(session, this.token, event.effectiveItems())
        syncPromos(session, this.token, event.promos)
    }

    override fun initialize(session: WriteSession, event: ProductBasedCollectionEvent) = Unit

    private fun syncItems(
        session: WriteSession,
        productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
        eventItems: List<ProductBasedCollectionEvent.Item>,
    ) {
        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = items,
            createsAndUpdates = eventItems,
            getUniqueIdentifierFromInput = { it.token },
            getUniqueIdentifierFromDbEntity = { it.token },
            createDbEntity = { eventItem ->
                val dbNewItem = DbProductBasedCollectionItem()
                dbNewItem.sync(session, productBasedCollectionToken, eventItem)
                items.add(dbNewItem)
            },
            updateDbEntity = { dbItem, eventItem ->
                dbItem.sync(session, productBasedCollectionToken, eventItem)
            },
            deleteDbEntity = { dbItem ->
                session.delete(dbItem)
                session.flush()
                items.remove(dbItem)
            },
            preCreateDbEntities = { session.flush() },
        )
    }

    private fun syncPromos(
        session: WriteSession,
        productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
        eventPromos: List<ProductBasedCollectionEvent.Promo>,
    ) {
        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = promos,
            createsAndUpdates = eventPromos,
            getUniqueIdentifierFromInput = { it.token },
            getUniqueIdentifierFromDbEntity = { it.token },
            createDbEntity = { eventPromo ->
                val dbNewPromo = DbProductBasedCollectionPromo()
                dbNewPromo.sync(session, productBasedCollectionToken, eventPromo)
                promos.add(dbNewPromo)
            },
            updateDbEntity = { dbPromo, eventPromo ->
                dbPromo.sync(session, productBasedCollectionToken, eventPromo)
            },
            deleteDbEntity = { dbPromo ->
                session.delete(dbPromo)
                session.flush()
                promos.remove(dbPromo)
            },
            preCreateDbEntities = { session.flush() },
        )
    }
}
