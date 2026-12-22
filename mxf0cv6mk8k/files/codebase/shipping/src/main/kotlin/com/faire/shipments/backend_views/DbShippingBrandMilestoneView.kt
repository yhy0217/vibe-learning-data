package com.faire.shipments.backend_views

import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadOnlyEntity
import com.faire.proto.data.UserMilestone
import com.faire.users.DbBrandMilestoneView
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EntityListeners
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.OneToOne
import javax.persistence.Table

@TagProductArea(ProductArea.SHIPPING)
@EntityListeners(ReadOnlyEntity::class)
@YawnEntity
@Entity(name = "migrating_shipping_brand_milestones_view")
@Table(name = "brand_milestones")
class DbShippingBrandMilestoneView :
    DbBrandMilestoneView,
    DbTimestampedEntity(),
    Wireable<UserMilestone> {

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbShippingBrandMilestoneView>

    @OneToOne(fetch = FetchType.LAZY)
    lateinit var brand: DbMigratingShippingBrandViewById

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    override lateinit var brandMilestone: UserMilestone.BrandMilestone

    @Column(nullable = false)
    override var count: Long = 1L

    override fun toWire(wireAdapter: WireAdapter): UserMilestone {
        return UserMilestone(
            count = count,
            createdAt = createdAt.millis,
            updatedAt = updatedAt.millis,
            brandMilestone = brandMilestone,
        )
    }
}
