package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.users.AccountUserEvent
import com.faire.users.AccountUserStatus
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "account_users")
internal class DbAccountUser internal constructor() :
    DbReplicatedEntity<AccountUserEvent>,
    DbExposedEntity<TokenType.ACCOUNT_USER> {
    @Transient
    override val id: Id<DbAccountUser> = Id.Companion.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<TokenType.ACCOUNT_USER>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    var brandToken: Token<TokenType.BRAND>? = null

    @Column
    var retailerToken: Token<TokenType.RETAILER>? = null

    @Column
    var userToken: Token<TokenType.USER>? = null

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var status: AccountUserStatus
        protected set

    override fun sync(event: AccountUserEvent) {
        sourceVersion = event.version
        status = event.status
        userToken = event.userToken
        brandToken = event.brandToken
        retailerToken = event.retailerToken
    }

    override fun initialize(session: WriteSession, event: AccountUserEvent) {
        token = event.token
    }
}
