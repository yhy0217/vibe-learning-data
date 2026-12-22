package com.faire.layout.replication

import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailerMilestone
import com.faire.layout.persistence.DbRetailerMilestoneTable
import com.faire.layout.retailers.CachedRetailerMilestoneDataLoader
import com.faire.layout.retailers.LayoutMilestones
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.users.UserMilestoneEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class RetailerMilestoneEventConsumer @Inject internal constructor(
    private val retailerMilestoneDataLoader: CachedRetailerMilestoneDataLoader,
) : ReplicatedEntityEventConsumer<DbRetailerMilestone, UserMilestoneEvent>() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: UserMilestoneEvent,
    ): DbRetailerMilestone? {
        val retailerToken = event.retailerToken ?: return null

        return session.createYawnCriteria(DbRetailerMilestoneTable) { milestones ->
            addIn(milestones.cid.retailerToken, retailerToken)
            addIn(milestones.cid.retailerMilestone, event.retailerMilestone!!)
        }.uniqueResult()
    }

    override fun shouldConsume(event: UserMilestoneEvent): Boolean {
        return event.retailerToken != null && event.retailerMilestone in LayoutMilestones.ALLOWED_MILESTONES
    }

    override fun consume(event: UserMilestoneEvent) {
        if (event.retailerToken == null) return
        retailerMilestoneDataLoader.invalidateCache(setOf(event.retailerToken!!))
        super.consume(event)
    }
}
