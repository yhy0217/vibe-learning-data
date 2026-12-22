package com.faire.shipments.event_consumers

import com.faire.proto.data.UserMilestone.BrandMilestone
import com.faire.proto.data.UserMilestone.BrandMilestone.BRAND_DISMISSED_GLOBAL_INSURANCE_OPT_IN_BANNER
import com.faire.proto.data.UserMilestone.BrandMilestone.BRAND_SEEN_GLOBAL_INSURANCE_OPT_IN_BANNER
import com.faire.shipping.persistence.entities.DbShippingBrandMilestone

/**
 * The brand milestones shipping replicates into [DbShippingBrandMilestone]. Rows for every other milestone stay out of
 * shipping's CockroachDB store, so this set must list a milestone before any shipping code can read it.
 *
 * Adding one means backfilling the rows that already exist, because replication only carries milestones changed after
 * the consumer starts accepting them:
 *
 * 1. add the milestone here and deploy shipping,
 * 2. run the `PublishableEntityBackfill` for `brand_milestones`,
 * 3. add the code that reads it.
 */
internal object ShippingReplicatedBrandMilestones {
    val MILESTONES: Set<BrandMilestone> = setOf(
        BRAND_DISMISSED_GLOBAL_INSURANCE_OPT_IN_BANNER,
        BRAND_SEEN_GLOBAL_INSURANCE_OPT_IN_BANNER,
    )
}
