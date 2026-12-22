package com.faire.catalogs.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.event.ReplicatedEntityWriteEnforcerException
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.products.ProductSwatchDismissedEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_swatch_promotion_banner_dismissed")
@ReplicatedEntityWriteEnforcerException(
    jiraTicket = "FD-261994",
    exceptionReason = """
        This entity needs to be revisited to determine whether it needs to be migrated to catalogs at all.
        """,
)
class DbCatalogProductSwatchPromotionBannerDismissed() :
    DbTimestampedEntity(), DbReplicatedEntity<ProductSwatchDismissedEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductSwatchPromotionBannerDismissed>
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    override fun sync(event: ProductSwatchDismissedEvent) {
        productToken = event.productToken
        createdAt = event.dismissedAt
    }

    constructor(productToken: Token<PRODUCT>) : this() {
        this.id = Id.generate()
        this.productToken = productToken
    }

    override fun initialize(session: WriteSession, event: ProductSwatchDismissedEvent) {
        id = Id.generate()
    }
}
