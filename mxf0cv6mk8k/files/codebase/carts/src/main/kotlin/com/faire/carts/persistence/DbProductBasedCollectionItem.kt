package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_ITEM
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@LoggedEntity
@Entity
@Table(name = "product_based_collection_items")
@IdClass(DbProductBasedCollectionItem.PrimaryKey::class)
internal class DbProductBasedCollectionItem internal constructor() : DbExposedEntity<PRODUCT_BASED_COLLECTION_ITEM> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbProductBasedCollectionItem> {
        @Column(name = "token")
        private lateinit var token: Token<PRODUCT_BASED_COLLECTION_ITEM>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT_BASED_COLLECTION_ITEM>
        protected set

    @Transient
    override val id: Id<DbProductBasedCollectionItem> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_token", updatable = false, insertable = false)
    lateinit var product: DbProduct

    @Column(name = "product_token", updatable = false)
    lateinit var productToken: Token<PRODUCT>

    @Column(name = "product_based_collection_token", updatable = false)
    lateinit var productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>

    fun sync(
        session: WriteSession,
        productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
        eventItem: ProductBasedCollectionEvent.Item,
    ) {
        this.token = eventItem.token
        this.productToken = eventItem.productToken
        this.productBasedCollectionToken = productBasedCollectionToken
        session.save(this)
    }
}
