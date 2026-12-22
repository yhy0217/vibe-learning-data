package com.faire.shop_integration.faire.brand

import com.faire.blacklister.BlacklistEvent
import com.faire.common.Token
import com.faire.common.TokenType.BLACKLIST
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.BlacklistRequest.BlacklistAction
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Table
import javax.persistence.Version

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
@Entity
@YawnEntity
@Table(name = "faire_brand_blacklists")
internal class DbFaireBrandBlacklist :
    DbExposedEntity<BLACKLIST>,
    DbTimestampedEntity(),
    DbReplicatedEntity<BlacklistEvent> {

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbFaireBrandBlacklist>

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false, updatable = false)
    override lateinit var token: Token<BLACKLIST>
        protected set

    @Column(nullable = false)
    override var sourceVersion: Long = 0L

    @Column(nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var action: BlacklistAction
        protected set

    @Column(nullable = false)
    var deleted: Boolean = false
        protected set

    override fun sync(event: BlacklistEvent) {
        token = event.token
        brandToken = checkNotNull(event.brandToken) { "Brand blacklist event is missing a brand token: ${event.token}" }
        action = event.action
        deleted = event.deleted
    }

    override fun initialize(session: WriteSession, event: BlacklistEvent) = Unit
}
