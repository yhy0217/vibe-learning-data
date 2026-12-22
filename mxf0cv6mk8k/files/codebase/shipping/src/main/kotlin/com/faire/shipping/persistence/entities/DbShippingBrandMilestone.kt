package com.faire.shipping.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.proto.data.UserMilestone
import com.faire.users.BrandMilestoneEvent
import com.faire.users.DbBrandMilestoneView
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

/**
 * Shipping's CockroachDB copy of the monolith's `brand_milestones` table, kept up to date by
 * [com.faire.shipments.event_consumers.ShippingBrandMilestoneBatchReplicatedEntityEventConsumer].
 */
@YawnEntity
@TagProductArea(ProductArea.SHIPPING)
@Entity(name = "shipping_brand_milestones")
@Table(name = "brand_milestones")
@IdClass(DbShippingBrandMilestone.PrimaryKey::class)
class DbShippingBrandMilestone :
    DbShippingBrandMilestoneBase(),
    DbBrandMilestoneView,
    DbReplicatedEntity<BrandMilestoneEvent> {

    @Embeddable
    internal data class PrimaryKey(
        @Column(nullable = false, updatable = false)
        var brandToken: Token<BRAND>,

        @Column(nullable = false, updatable = false)
        @Enumerated(EnumType.STRING)
        var brandMilestone: UserMilestone.BrandMilestone,
    ) : SerializablePrimaryKey<DbShippingBrandMilestone>

    @Transient
    override val id: Id<DbShippingBrandMilestone> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(nullable = false, updatable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @javax.persistence.Id
    @Column(nullable = false, updatable = false)
    @Enumerated(EnumType.STRING)
    override lateinit var brandMilestone: UserMilestone.BrandMilestone
        protected set

    override fun sync(event: BrandMilestoneEvent) {
        count = event.count

        val eventCreatedAt = event.createdAt
        if (eventCreatedAt != null) {
            createdAt = eventCreatedAt
        }
    }

    override fun initialize(session: WriteSession, event: BrandMilestoneEvent) {
        brandToken = event.brandToken
        brandMilestone = event.brandMilestone
    }
}
