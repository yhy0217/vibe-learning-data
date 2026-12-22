package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.retailers.RetailerStoreEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@LoggedEntity
@Entity
@IdClass(DbRetailer.PrimaryKey::class)
@Table(name = "retailer_stores")
internal class DbRetailerStore :
    DbTimestampedEntity(),
    DbExposedEntity<RETAILER_STORE>,
    DbReplicatedEntity<RetailerStoreEvent> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbRetailerStore> {
        @Column(name = "token")
        private lateinit var token: Token<RETAILER_STORE>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<RETAILER_STORE>
        protected set

    @Transient
    override val id: Id<DbRetailerStore> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column
    lateinit var retailerToken: Token<TokenType.RETAILER>

    @Column
    var deleted: Boolean = false

    @Column(name = "default_store")
    var default: Boolean = false

    @Column
    var storefrontAddressToken: Token<ADDRESS>? = null

    override fun initialize(session: WriteSession, event: RetailerStoreEvent) = Unit

    override fun sync(event: RetailerStoreEvent) {
        this.token = event.token
        this.retailerToken = event.retailerToken
        this.deleted = event.deleted
        this.sourceVersion = event.version
        this.createdAt = event.createdAt
        this.updatedAt = event.updatedAt
        this.default = event.default
        this.storefrontAddressToken = event.storefrontAddressToken
    }
}
