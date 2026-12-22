package com.faire.carts.persistence

import com.faire.carts.v2.CartProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.BatchSize
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "products_flattened")
@IdClass(DbProductFlattened.PrimaryKey::class)
@BatchSize(size = 100)
internal class DbProductFlattened : DbExposedEntity<PRODUCT> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbProductFlattened> {
        @Column(name = "token")
        private lateinit var token: Token<PRODUCT>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT>
        protected set

    @Transient
    override val id: Id<DbProductFlattened> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    @SerializeAsJson
    lateinit var cartProductFlattened: CartProduct

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            productToken: Token<PRODUCT>,
            cartProduct: CartProduct,
        ): DbProductFlattened {
            val dbProductFlattened = DbProductFlattened().apply {
                token = productToken
                this.cartProductFlattened = cartProduct
            }

            session.save(dbProductFlattened)
            return dbProductFlattened
        }
    }
}
