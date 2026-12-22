@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.persistence.replicated.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.UserMilestone
import com.faire.users.BrandMilestoneEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

/**
 * Only a subset of milestones are replicated to catalogs service from the users (monolith) service.
 * Find the list of allowed milestones in [com.faire.catalogs.brand.service.CatalogsBrandMilestones.ALLOWED_MILESTONES].
 */
@YawnEntity
@Entity
@Table(name = "brand_milestones")
class DbCatalogBrandMilestone :
    DbTimestampedEntity(),
    DbReplicatedEntity<BrandMilestoneEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogBrandMilestone>
        protected set

    @Version
    @Column
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private lateinit var brandMilestone: UserMilestone.BrandMilestone

    @Column(nullable = false)
    var count: Long = 1L
        protected set

    override fun sync(event: BrandMilestoneEvent) {
        brandToken = event.brandToken
        brandMilestone = event.brandMilestone
        count = event.count
        if (event.createdAt != null) {
            createdAt = event.createdAt!!
        }
    }

    override fun initialize(session: WriteSession, event: BrandMilestoneEvent) {
        id = Id.generate()
    }
}
