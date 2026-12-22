package com.faire.catalogs.persistence.replicated.entities

import com.faire.common.Token
import com.faire.common.TokenType.ACCOUNT_USER
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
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

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
@YawnEntity
@Entity
@Table(name = "account_users")
class DbCatalogAccountUser : DbExposedEntity<ACCOUNT_USER>, DbReplicatedEntity<AccountUserEvent> {
    @Transient
    override val id: Id<DbCatalogAccountUser> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<ACCOUNT_USER>
        protected set

    @Column
    var userToken: Token<USER>? = null
        protected set

    @Column
    var brandToken: Token<BRAND>? = null
        protected set

    @Column
    var retailerToken: Token<RETAILER>? = null
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var status: AccountUserStatus
        protected set

    override fun sync(event: AccountUserEvent) {
        token = event.token
        userToken = event.userToken
        brandToken = event.brandToken
        retailerToken = event.retailerToken
        status = event.status
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: AccountUserEvent) = Unit
}
