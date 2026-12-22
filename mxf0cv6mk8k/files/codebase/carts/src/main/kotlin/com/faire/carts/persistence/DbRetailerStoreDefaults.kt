package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.proto.data.Address
import com.faire.retailers.RetailerStoreDefaultsEvent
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
@IdClass(DbRetailerStoreDefaults.PrimaryKey::class)
@Table(name = "retailer_store_defaults")
class DbRetailerStoreDefaults :
    DbTimestampedEntity(),
    DbReplicatedEntity<RetailerStoreDefaultsEvent> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbRetailerStoreDefaults> {
        @Column(name = "retailer_store_token")
        private lateinit var retailerStoreToken: Token<RETAILER_STORE>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var retailerStoreToken: Token<RETAILER_STORE>
        protected set

    @Transient
    override val id: Id<DbRetailerStoreDefaults> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column
    var defaultShippingAddressToken: Token<ADDRESS>? = null

    override fun initialize(session: WriteSession, event: RetailerStoreDefaultsEvent) = Unit

    override fun sync(event: RetailerStoreDefaultsEvent) {
        this.retailerStoreToken = event.retailerStoreToken
    }

    override fun syncChildEntities(session: WriteSession, event: RetailerStoreDefaultsEvent) {
        syncDefaultShippingAddress(session, event.defaultShippingAddress)
    }

    private fun syncDefaultShippingAddress(session: WriteSession, newDefaultAddress: Address?) {
        defaultShippingAddressToken = if (newDefaultAddress != null) {
            DbAddress.Factory.getOrCreate(session, newDefaultAddress).token
        } else {
            null
        }
    }
}
