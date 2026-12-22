package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.core.cache.WireAdapter
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.DbLocalizableEntity
import com.faire.localization.LocaleKey
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.product_based_collections.ProductBasedCollectionLocalizedDataEvent
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionType
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import java.io.Serializable
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType.STRING
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_based_collections")
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class DbProductBasedCollection :
    DbExposedEntity<PRODUCT_BASED_COLLECTION>,
    DbReplicatedEntity<ProductBasedCollectionEvent>,
    DbLocalizableEntity<DbProductBasedCollection.DbLocalizedData>,
    SerializableForHibernateBugHHH7668 {

    @Transient
    override val id: Id<DbProductBasedCollection> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT_BASED_COLLECTION>

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column
    lateinit var brandToken: Token<BRAND>

    @Column
    @Enumerated(STRING)
    lateinit var type: ProductBasedCollectionType

    @Column
    @Enumerated(STRING)
    lateinit var state: ProductBasedCollectionState

    @Column
    var ordering: Int? = null

    @Column
    var sourceUpdatedAt: DateTime? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "image_token")
    var image: DbLayoutImage? = null

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_based_collection_token", referencedColumnName = "token")
    val items = mutableListOf<DbProductBasedCollectionItem>()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_based_collection_token", referencedColumnName = "token")
    override val localizedData = mutableListOf<DbLocalizedData>()

    override fun sync(event: ProductBasedCollectionEvent) {
        brandToken = event.brandToken
        type = event.type
        state = event.state
        ordering = event.ordering
        sourceUpdatedAt = event.updatedAt
        sourceVersion = event.version
    }

    override fun syncChildEntities(session: WriteSession, event: ProductBasedCollectionEvent) {
        image = DbLayoutImage.syncImage(session, image, event.image)
        syncItems(session, event.token, event.effectiveItems())
    }

    override fun initialize(session: WriteSession, event: ProductBasedCollectionEvent) {
        token = event.token
    }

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

    fun toWireWithoutItems(wireAdapter: WireAdapter): ProductBasedCollection {
        val dbLocalizedData = wireAdapter.getDataForLocale(this)

        return ProductBasedCollection(
            token = this.token.id,
            name = dbLocalizedData?.name,
            description = dbLocalizedData?.description,
            state = this.state,
            type = this.type,
            version = this.version,
        )
    }

    @YawnEntity
    @Entity
    @Table(name = "product_based_collections_localized_data")
    internal class DbLocalizedData :
        DbReplicatedEntity<ProductBasedCollectionLocalizedDataEvent>,
        DbCompositeKeyEntity<DbLocalizedData.DbLocalizedDataId, DbLocalizedData>,
        DbBaseLocalizedData(),
        Serializable {

        @Embeddable
        data class DbLocalizedDataId(
            @Column(updatable = false, nullable = false)
            var localeId: LocaleKey,

            @Column(name = "product_based_collection_token", nullable = false)
            var productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
        ) : CompositeId<DbLocalizedData> {
            override val id: Id<DbLocalizedData>
                get() = Id.of(0)
        }

        @EmbeddedId
        override lateinit var cid: DbLocalizedDataId
            protected set

        @Column
        @Version
        override var version: Long = 0

        @Column
        override var sourceVersion: Long = 0

        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn(
            name = "product_based_collection_token",
            referencedColumnName = "token",
            insertable = false,
            updatable = false,
        )
        lateinit var productBasedCollection: DbProductBasedCollection

        @Column
        var name: String? = null
            protected set

        @Column
        var description: String? = null
            protected set

        override val localeKey: LocaleKey
            get() = cid.localeId

        override fun sync(event: ProductBasedCollectionLocalizedDataEvent) {
            name = event.nameTranslation?.text
            description = event.descriptionTranslation?.text
            sourceVersion = event.version
        }

        override fun initialize(session: WriteSession, event: ProductBasedCollectionLocalizedDataEvent) {
            cid = DbLocalizedDataId(
                localeId = event.localeKey,
                productBasedCollectionToken = event.parentToken,
            )
        }
    }
}
