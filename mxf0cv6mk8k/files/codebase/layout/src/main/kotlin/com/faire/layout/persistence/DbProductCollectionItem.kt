package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PREPACK_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductCollection
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType.STRING
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_collection_items")
internal class DbProductCollectionItem : DbExposedEntity<PREPACK_ITEM> {
    @get:Transient
    override val id: Id<DbProductCollectionItem>
        get() = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PREPACK_ITEM>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column(name = "product_collection_token", updatable = false, nullable = false)
    lateinit var productCollectionToken: Token<PREPACK>
        protected set

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_option_token", updatable = false, insertable = false)
    var productOption: DbProductOption? = null

    @Column(name = "product_option_token", updatable = false, nullable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(nullable = false)
    var quantity: Long = 0

    @Column
    @Enumerated(STRING)
    lateinit var productCollectionState: ProductCollection.State

    private constructor(
        token: Token<PREPACK_ITEM>,
        productCollectionToken: Token<PREPACK>,
        productOptionToken: Token<PRODUCT_OPTION>,
        productToken: Token<PRODUCT>,
        quantity: Long,
        productCollectionState: ProductCollection.State,
    ) : super() {
        this.token = token
        this.productCollectionToken = productCollectionToken
        this.productOptionToken = productOptionToken
        this.productToken = productToken
        this.quantity = quantity
        this.productCollectionState = productCollectionState
    }

    internal object Factory {
        fun insert(
            session: WriteSession,
            token: Token<PREPACK_ITEM>,
            productCollectionToken: Token<PREPACK>,
            productOptionToken: Token<PRODUCT_OPTION>,
            productToken: Token<PRODUCT>,
            quantity: Long,
            productCollectionState: ProductCollection.State,
        ): DbProductCollectionItem {
            return session.save(
                DbProductCollectionItem(
                    token = token,
                    productCollectionToken = productCollectionToken,
                    productOptionToken = productOptionToken,
                    productToken = productToken,
                    quantity = quantity,
                    productCollectionState = productCollectionState,
                ),
            )
        }
    }
}
