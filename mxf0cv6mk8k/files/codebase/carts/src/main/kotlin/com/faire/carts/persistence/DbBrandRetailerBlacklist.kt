package com.faire.carts.persistence

import com.faire.blacklister.BlacklistEvent
import com.faire.common.Token
import com.faire.common.TokenType.BLACKLIST
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.proto.data.BlacklistRequest.BlacklistAction
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@IdClass(DbBrandRetailerBlacklist.PrimaryKey::class)
@Table(name = "brand_retailer_blacklists")
class DbBrandRetailerBlacklist :
    DbEntity,
    DbReplicatedEntity<BlacklistEvent>,
    DbExposedEntity<BLACKLIST> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbBrandRetailerBlacklist> {
        @Column(name = "token")
        private lateinit var token: Token<BLACKLIST>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<BLACKLIST>
        protected set

    // We aren't using `id`. This exists only to play nice with `DbEntity`
    @Transient
    override val id: Id<DbBrandRetailerBlacklist> = Id.of(0)
    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(name = "brand_token")
    lateinit var brandToken: Token<BRAND>

    @Column(name = "retailer_token")
    lateinit var retailerToken: Token<RETAILER>

    @Column(updatable = false)
    @Enumerated(value = EnumType.STRING)
    lateinit var action: BlacklistAction
        protected set

    @Column(updatable = false)
    var reason: String? = null
        protected set

    @Column
    var deleted: Boolean = false

    override fun sync(event: BlacklistEvent) {
        token = event.token
        sourceVersion = event.version
        // consumer only syncs events with brand and retailer token
        retailerToken = event.retailerToken!!
        brandToken = event.brandToken!!
        action = event.action
        reason = event.reason
        deleted = event.deleted
    }

    override fun initialize(session: WriteSession, event: BlacklistEvent) = Unit
}
