package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_based_collection_items")
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class DbProductBasedCollectionItem :
    DbExposedEntity<PRODUCT_BASED_COLLECTION_ITEM>,
    SerializableForHibernateBugHHH7668 {

    @Transient
    override val id: Id<DbProductBasedCollectionItem> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT_BASED_COLLECTION_ITEM>

    @Column
    @Version
    var version: Long = 0

    @Column(name = "product_based_collection_token")
    lateinit var productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>

    @Column
    lateinit var productToken: Token<PRODUCT>

    @Column
    var ordering: Int? = null

    fun sync(
        session: WriteSession,
        productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
        eventItem: ProductBasedCollectionEvent.Item,
    ) {
        this.token = eventItem.token
        this.productToken = eventItem.productToken
        this.productBasedCollectionToken = productBasedCollectionToken
        this.ordering = eventItem.ordering
        session.save(this)
    }
}
