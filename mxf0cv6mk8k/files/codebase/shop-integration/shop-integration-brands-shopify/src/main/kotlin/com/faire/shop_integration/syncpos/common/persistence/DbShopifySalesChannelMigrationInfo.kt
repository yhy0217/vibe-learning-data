package com.faire.shop_integration.syncpos.common.persistence

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.Immutable
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Table

@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
@Entity
@Table(name = "shopify_sales_channel_migration_info")
@Immutable
@YawnEntity
internal class DbShopifySalesChannelMigrationInfo() : DbEntity, DbTimestampedEntity() {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbShopifySalesChannelMigrationInfo>

    @Column
    lateinit var posLinkId: Id<DbPosLink>
        protected set

    @Column
    lateinit var oldPosAccessToken: String
        protected set

    constructor(
        posLinkId: Id<DbPosLink>,
        posAccessToken: String,
    ) : this() {
        this.posLinkId = posLinkId
        this.oldPosAccessToken = posAccessToken
    }
}
