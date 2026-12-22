package com.faire.catalogs.persistence.product_based_collections.entities

import com.faire.catalogs.persistence.search.RecomputeBrandProductSearchIndexOnUpdate
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_based_collection_items")
@TagProductArea(ProductArea.CORE_COLLECTIONS)
class DbCatalogProductBasedCollectionItem :
    DbTimestampedEntity(),
    DbExposedEntity<PRODUCT_BASED_COLLECTION_ITEM> {

    @Transient
    override val id: Id<DbCatalogProductBasedCollectionItem> = Id.of(0)

    @javax.persistence.Id
    override lateinit var token: Token<PRODUCT_BASED_COLLECTION_ITEM>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    var sourceVersion: Long = 0

    @Column(name = "product_based_collection_token")
    lateinit var productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>

    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.PRODUCT_COLLECTIONS)
    @Column(name = "product_token")
    lateinit var productToken: Token<PRODUCT>

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_based_collection_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    lateinit var collection: DbCatalogProductBasedCollection
        protected set

    internal fun initialize(
        session: WriteSession,
        item: ProductBasedCollectionEvent.Item,
    ) {
        token = item.token
    }

    internal fun sync(
        session: WriteSession,
        productCollection: DbCatalogProductBasedCollection,
        item: ProductBasedCollectionEvent.Item,
    ) {
        productBasedCollectionToken = productCollection.token
        productToken = item.productToken
        sourceVersion = productCollection.sourceVersion
        session.save(this)
    }
}
