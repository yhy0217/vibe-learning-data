package com.faire.shipping.persistence.entities

import com.faire.persistence.DbTimestampedEntity
import javax.persistence.Column
import javax.persistence.MappedSuperclass

/**
 * Column layout shared by shipping and the monolith `brand_milestones` table.
 */
@MappedSuperclass
abstract class DbShippingBrandMilestoneBase : DbTimestampedEntity() {
    @Column(nullable = false)
    var count: Long = 1L
        internal set
}
