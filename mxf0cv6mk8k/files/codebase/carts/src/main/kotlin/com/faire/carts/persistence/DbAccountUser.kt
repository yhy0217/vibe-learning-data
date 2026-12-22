package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.ACCOUNT_USER
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.users.AccountUserEvent
import com.faire.users.AccountUserStatus
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "account_users")
@IdClass(DbAccountUser.PrimaryKey::class)
internal class DbAccountUser internal constructor() : DbReplicatedEntity<AccountUserEvent> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbAccountUser> {
        @Column(name = "token")
        private lateinit var token: Token<ACCOUNT_USER>
    }

    @Transient
    override val id: Id<DbAccountUser> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var token: Token<ACCOUNT_USER>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(name = "brand_token")
    var brandToken: Token<BRAND>? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "retailer_token", insertable = false, updatable = false)
    var retailer: DbRetailer? = null

    @Column(name = "retailer_token")
    var retailerToken: Token<RETAILER>? = null

    @Column(name = "user_token")
    var userToken: Token<USER>? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(insertable = false, updatable = false)
    var user: DbUser? = null

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var status: AccountUserStatus
        protected set

    @Column(updatable = false)
    lateinit var createdAt: DateTime

    @Column
    lateinit var updatedAt: DateTime

    override fun sync(event: AccountUserEvent) {
        token = event.token
        sourceVersion = event.version
        status = event.status
        userToken = event.userToken
        brandToken = event.brandToken
        retailerToken = event.retailerToken
        createdAt = event.createdAt
        updatedAt = event.updatedAt
    }

    override fun initialize(session: WriteSession, event: AccountUserEvent) = Unit
}
