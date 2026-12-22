package com.faire.layout.persistence

import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.prepack.ProductCollectionLocalizedDataEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.core.event.DbReplicatedEntity
import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.DbLocalizableEntity
import com.faire.localization.LocaleKey
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ProductCollection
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
@Table(name = "product_collections")
internal class DbProductCollection :
    DbExposedEntity<PREPACK>,
    DbReplicatedEntity<ProductCollectionEvent>,
    DbLocalizableEntity<DbProductCollection.DbLocalizedData>,
    SerializableForHibernateBugHHH7668 {
    @Transient
    override val id: Id<DbProductCollection> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PREPACK>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column
    @Enumerated(STRING)
    lateinit var state: ProductCollection.State
        protected set

    @Column
    var name: String? = null
        protected set

    @Column
    var description: String? = null
        protected set

    @Column(name = "brand_token")
    var brandToken: Token<BRAND>? = null
        protected set

    @Column
    @Enumerated(STRING)
    var bundle: ProductCollection.CollectionBundle? = null
        protected set

    @Column(name = "idempotence_token")
    var idempotenceToken: String? = null
        protected set

    @Column(name = "has_preorders")
    var hasPreorders: Boolean? = null
        protected set

    @Column
    var sourceCreatedAt: DateTime? = null
        protected set

    @Column
    var sourceUpdatedAt: DateTime? = null
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_collection_token", referencedColumnName = "token")
    val items = mutableListOf<DbProductCollectionItem>()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_collection_token", referencedColumnName = "token")
    override val localizedData = mutableListOf<DbLocalizedData>()

    override fun sync(event: ProductCollectionEvent) {
        state = event.state
        sourceVersion = event.version
        description = event.description
        brandToken = event.brandToken
        sourceCreatedAt = event.createdAt ?: sourceCreatedAt
        sourceUpdatedAt = event.updatedAt ?: sourceUpdatedAt

        val extraData = event.extraDataForCatalogSync
        if (extraData != null) {
            name = extraData.name
            bundle = extraData.bundle
            idempotenceToken = extraData.idempotenceToken
            hasPreorders = extraData.hasPreorders
        } else {
            name = null
            bundle = null
            idempotenceToken = null
            hasPreorders = null
        }
    }

    override fun syncChildEntities(session: WriteSession, event: ProductCollectionEvent) {
        val dbItems = session.createYawnCriteria(DbProductCollectionItemTable) { items ->
            addEq(items.productCollectionToken, event.token)
        }.list()

        for (dbItem in dbItems) {
            val matchedItem = event.prepackItems.firstOrNull { it.token == dbItem.token }
            if (matchedItem == null) {
                session.delete(dbItem)
                session.flush()
            } else {
                dbItem.quantity = matchedItem.quantity
                dbItem.productCollectionState = event.state
            }
        }

        for (item in event.prepackItems) {
            val matchedItem = dbItems.firstOrNull { it.token == item.token }
            if (matchedItem == null) {
                DbProductCollectionItem.Factory.insert(
                    session,
                    token = item.token,
                    productCollectionToken = event.token,
                    productOptionToken = item.productOptionToken,
                    productToken = item.productToken,
                    quantity = item.quantity,
                    productCollectionState = event.state,
                )
            }
        }
    }

    override fun initialize(session: WriteSession, event: ProductCollectionEvent) {
        token = event.token
    }

    @YawnEntity
    @Entity
    @Table(name = "product_collections_localized_data")
    internal class DbLocalizedData :
        DbReplicatedEntity<ProductCollectionLocalizedDataEvent>,
        DbCompositeKeyEntity<DbLocalizedData.DbLocalizedDataId, DbLocalizedData>,
        DbBaseLocalizedData(),
        Serializable {
        @Embeddable
        data class DbLocalizedDataId(
            @Column(updatable = false, nullable = false)
            var localeId: LocaleKey,

            @Column(name = "product_collection_token", nullable = false)
            var productCollectionToken: Token<PREPACK>,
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
            name = "product_collection_token",
            referencedColumnName = "token",
            insertable = false,
            updatable = false,
        )
        lateinit var productCollection: DbProductCollection

        @Column
        var name: String? = null
            protected set

        override val localeKey: LocaleKey
            get() = cid.localeId

        override fun sync(event: ProductCollectionLocalizedDataEvent) {
            val eventNameTranslation = event.nameTranslation
            if (eventNameTranslation != null) {
                name = eventNameTranslation.text
            }
            sourceVersion = event.version
        }

        override fun initialize(session: WriteSession, event: ProductCollectionLocalizedDataEvent) {
            cid = DbLocalizedDataId(
                localeId = event.localeKey,
                productCollectionToken = event.parentToken,
            )
        }
    }
}
