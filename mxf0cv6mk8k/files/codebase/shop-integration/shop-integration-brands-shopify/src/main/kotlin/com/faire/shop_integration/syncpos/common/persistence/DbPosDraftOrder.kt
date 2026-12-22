package com.faire.shop_integration.syncpos.common.persistence

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.yawn.YawnEntity
import java.time.Instant
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Table
import javax.persistence.Version

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
@Entity
@Table(name = "pos_draft_orders")
@YawnEntity
internal class DbPosDraftOrder() : DbEntity, DbTimestampedEntity() {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbPosDraftOrder>

    @Column(nullable = false, updatable = false)
    lateinit var posLinkId: Id<DbPosLink>

    @Column(nullable = false, updatable = false)
    lateinit var externalId: String

    @Column(nullable = false)
    lateinit var externalCreatedAt: Instant

    @Column(nullable = false)
    lateinit var externalUpdatedAt: Instant

    @Column
    @Version
    var version: Long = 0
        protected set

    constructor(
        posLinkId: Id<DbPosLink>,
        externalId: String,
        externalCreatedAt: Instant,
        externalUpdatedAt: Instant,
    ) : this() {
        this.posLinkId = posLinkId
        this.externalId = externalId
        this.externalCreatedAt = externalCreatedAt
        this.externalUpdatedAt = externalUpdatedAt
    }
}
