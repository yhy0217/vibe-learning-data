package com.faire.users

import com.faire.persistence.DbEntity
import com.faire.proto.data.UserMilestone

/**
 * Share interface for viewing the brand_milestones table between services.
 */
interface DbBrandMilestoneView : DbEntity {
    val brandMilestone: UserMilestone.BrandMilestone
    val count: Long
}
