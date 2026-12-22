package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.retailers.RetailerStoreEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "retailer_stores")
internal class DbRetailerStore :
    DbTimestampedEntity(),
    DbExposedEntity<RETAILER_STORE>,
    DbReplicatedEntity<RetailerStoreEvent> {
    @Transient
    override val id: Id<DbRetailerStore> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<RETAILER_STORE>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    lateinit var retailerToken: Token<RETAILER>
        protected set

    @Column(nullable = false)
    var deleted: Boolean = false
        protected set

    @Column(name = "default_store", nullable = false)
    var default: Boolean = false
        protected set

    @Column
    var storefrontAddressToken: Token<ADDRESS>? = null
        protected set

    override fun initialize(session: WriteSession, event: RetailerStoreEvent) {
        this.token = event.token
    }

    override fun sync(event: RetailerStoreEvent) {
        retailerToken = event.retailerToken
        deleted = event.deleted
        sourceVersion = event.version
        createdAt = event.createdAt
        updatedAt = event.updatedAt
        default = event.default
        storefrontAddressToken = event.storefrontAddressToken
    }
}
