package com.faire.catalogs.brand.service

import com.faire.proto.data.UserMilestone.BrandMilestone.BRAND_HAS_SEEN_OOS_TO_PREORDER_FLOW_MODAL
import com.faire.proto.data.UserMilestone.BrandMilestone.BRAND_OOS_TO_PREORDER_BANNER_DISMISSED
import com.faire.proto.data.UserMilestone.BrandMilestone.HAS_SEEN_PRODUCT_BASED_COLLECTIONS

/**
 * List of milestones which have been replicated to catalogs service.
 * If we need to add a new milestone to this list, we also need to re-run the backfill so that we
 * replicate it prior to writing any code that reads it.
 * Steps:
 * 1) add the new milestone to this list & deploy catalogs
 * 2) run the PublishableEntityBackfill
 * 3) add code that reads the new milestone.
 */
object CatalogsBrandMilestones {
    val ALLOWED_MILESTONES = setOf(
        HAS_SEEN_PRODUCT_BASED_COLLECTIONS,
        BRAND_HAS_SEEN_OOS_TO_PREORDER_FLOW_MODAL,
        BRAND_OOS_TO_PREORDER_BANNER_DISMISSED,
    )
}
