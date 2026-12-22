package com.faire.shipping.backend_views

import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.UserMilestone
import com.faire.shipping.persistence.entities.DbShippingBrandMilestoneBase
import com.faire.users.BrandMilestoneEvent
import com.faire.users.DbBrandMilestoneView
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Transient

/**
 * MySQL-schema fixture for the monolith's `brand_milestones` table, used by shipping's MySQL-backed tests.
 *
 * Shares its column layout with [com.faire.shipping.persistence.entities.DbShippingBrandMilestone] via
 * [DbShippingBrandMilestoneBase]. It exists separately because the MySQL table is keyed on an auto-increment `id`,
 * reaches its brand through `brand_id` and has no `source_version` column, so the CockroachDB entity cannot be mapped
 * against it. Only one writable entity per table may be bound in a given application, so this one is bound by
 * `TestShippingPersistenceModule` while production binds the CRDB entity.
 */
@YawnEntity
@Entity(name = "test_shipping_brand_milestones_view")
@Table(name = "brand_milestones")
@TagProductArea(ProductArea.SHIPPING)
class DbTestShippingBrandMilestone internal constructor() :
    DbShippingBrandMilestoneBase(),
    DbBrandMilestoneView,
    DbReplicatedEntity<BrandMilestoneEvent> {

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbTestShippingBrandMilestone>

    @OneToOne(fetch = FetchType.LAZY)
    lateinit var brand: DbTestShippingBrand

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    override lateinit var brandMilestone: UserMilestone.BrandMilestone

    @Transient
    override var sourceVersion: Long = 0

    override fun sync(event: BrandMilestoneEvent) {
        count = event.count
        brandMilestone = event.brandMilestone

        val eventCreatedAt = event.createdAt
        if (eventCreatedAt != null) {
            createdAt = eventCreatedAt
        }
    }

    override fun initialize(session: WriteSession, event: BrandMilestoneEvent) {
        brandMilestone = event.brandMilestone
    }
}
