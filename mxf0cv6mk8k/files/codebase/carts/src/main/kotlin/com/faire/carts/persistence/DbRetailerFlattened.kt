package com.faire.carts.persistence

import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@IdClass(DbRetailerFlattened.PrimaryKey::class)
@Table(name = "retailers_flattened")
internal class DbRetailerFlattened :
    DbEntity,
    DbExposedEntity<RETAILER> {
    // This is a workaround so we can make `token` the primary key
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbRetailerFlattened> {
        @Column(name = "token")
        private lateinit var token: Token<RETAILER>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<RETAILER>
        protected set

    // We aren't using `id`. This exists only to play nice with `DbEntity`
    @Transient
    override val id: Id<DbRetailerFlattened> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    @SerializeAsJson
    lateinit var cartRetailer: CartRetailer

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            retailerToken: Token<RETAILER>,
            retailer: CartRetailer,
        ): DbRetailerFlattened {
            val dbRetailerFlattened = DbRetailerFlattened().apply {
                token = retailerToken
                this.cartRetailer = retailer
            }

            session.save(dbRetailerFlattened)
            return dbRetailerFlattened
        }
    }
}
