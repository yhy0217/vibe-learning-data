package com.faire.carts.persistence

import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PREPACK_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.Immutable
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Transient

@YawnEntity
@Entity
@Table(name = "product_collection_items")
@IdClass(DbProductCollectionItem.PrimaryKey::class)
@Immutable
internal class DbProductCollectionItem : DbEntity {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbProductCollectionItem> {
        @Column(name = "token")
        private lateinit var token: Token<PREPACK_ITEM>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var token: Token<PREPACK_ITEM>
        protected set

    @Transient
    override val id: Id<DbProductCollectionItem> = Id.of(0)

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_collection_token", updatable = false, insertable = false)
    lateinit var productCollection: DbProductCollection

    @Column(name = "product_collection_token", updatable = false)
    lateinit var productCollectionToken: Token<PREPACK>

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_option_token", updatable = false, insertable = false)
    var productOption: DbProductOption? = null

    @Column(name = "product_option_token", updatable = false)
    var productOptionToken: Token<PRODUCT_OPTION>? = null

    @RecomputeCartItemIssuesOnUpdate
    @Column(nullable = false)
    var quantity: Long = 0

    fun isActive(): Boolean {
        return productOption != null && productOption?.lifecycleState != Product.LifecycleState.SOFT_DELETED
    }

    internal object Factory {
        fun create(
            session: WriteSession,
            collection: DbProductCollection,
            event: ProductCollectionEvent.Item,
        ): DbProductCollectionItem {
            require(event.quantity > 0)
            val dbCollectionItem = DbProductCollectionItem().apply {
                this.token = event.token
                this.productCollection = collection
                this.productCollectionToken = collection.token
                this.productOptionToken = event.productOptionToken
                this.quantity = event.quantity
            }

            session.save(dbCollectionItem)
            return dbCollectionItem
        }
    }
}
