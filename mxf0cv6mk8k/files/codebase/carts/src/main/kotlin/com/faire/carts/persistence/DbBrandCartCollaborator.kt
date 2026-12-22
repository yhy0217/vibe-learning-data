package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.BRAND_CART_COLLABORATOR
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_cart_collaborators")
@IdClass(DbBrandCartCollaborator.PrimaryKey::class)
@TagProductArea(ProductArea.CART_COLLABORATION)
internal class DbBrandCartCollaborator :
    DbTimestampedEntity(),
    DbExposedEntity<BRAND_CART_COLLABORATOR> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbBrandCartCollaborator> {
        @Column(name = "token")
        private lateinit var token: Token<BRAND_CART_COLLABORATOR>
    }

    @Transient
    override val id: Id<DbBrandCartCollaborator> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    // TODO(sumit, September 18 2023): remove this column
    @Column
    var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<BRAND_CART_COLLABORATOR>
        protected set

    @Column(name = "user_token", updatable = false, nullable = false)
    lateinit var userToken: Token<USER>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false, updatable = false, insertable = false)
    lateinit var user: DbUser
        protected set

    @Column(name = "brand_cart_token", updatable = false, nullable = false)
    lateinit var brandCartToken: Token<BRAND_CART>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false, updatable = false, insertable = false)
    lateinit var brandCart: DbBrandCart
        protected set

    @Column(name = "brand_order_token")
    var brandOrderToken: Token<BRAND_ORDER>? = null

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            user: DbUser,
            brandCart: DbBrandCart,
            brandOrder: DbBrandOrder? = null,
        ): DbBrandCartCollaborator {
            val dbBrandCartCollaborator = DbBrandCartCollaborator().apply {
                this.userToken = user.token
                this.brandCartToken = brandCart.token
                this.brandCart = brandCart
                this.brandOrderToken = brandOrder?.token
                this.token = Token.generate()
            }
            return session.save(dbBrandCartCollaborator)
        }
    }
}
