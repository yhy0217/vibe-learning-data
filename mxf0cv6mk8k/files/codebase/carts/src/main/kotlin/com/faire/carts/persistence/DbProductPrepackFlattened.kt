package com.faire.carts.persistence

import com.faire.carts.v2.CartPrepackStructure
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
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
@Table(name = "product_prepacks_flattened")
@IdClass(DbProductPrepackFlattened.PrimaryKey::class)
@BatchSize(size = 100)
internal class DbProductPrepackFlattened : DbExposedEntity<PREPACK> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbProductPrepackFlattened> {
        @Column(name = "token")
        private lateinit var token: Token<PREPACK>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PREPACK>
        protected set

    @Transient
    override val id: Id<DbProductPrepackFlattened> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    @SerializeAsJson
    lateinit var cartPrepackStructure: CartPrepackStructure

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            cartPrepackStructure: CartPrepackStructure,
        ): DbProductPrepackFlattened {
            val dbProductPrepackFlattened = DbProductPrepackFlattened().apply {
                token = cartPrepackStructure.token
                this.cartPrepackStructure = cartPrepackStructure
            }

            session.save(dbProductPrepackFlattened)
            return dbProductPrepackFlattened
        }
    }
}
