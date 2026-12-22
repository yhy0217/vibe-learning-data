package com.faire.layout.replication

import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbUserMilestone
import com.faire.layout.persistence.DbUserMilestoneTable
import com.faire.layout.persistence.UserMilestoneId
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.UserMilestone.RetailerMilestone.NO_RETAILER_MILESTONE
import com.faire.users.UserMilestoneEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class UserMilestoneEventConsumer @Inject internal constructor() :
    BatchReplicatedEntityEventConsumer<DbUserMilestone, UserMilestoneEvent, UserMilestoneId>() {

    override fun shouldConsume(event: UserMilestoneEvent): Boolean {
        return event.retailerMilestone != null && event.retailerMilestone != NO_RETAILER_MILESTONE
    }

    override fun toEntityKey(event: UserMilestoneEvent): UserMilestoneId {
        return UserMilestoneId(
            userToken = event.userToken,
            retailerMilestone = event.retailerMilestone ?: NO_RETAILER_MILESTONE,
        )
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<UserMilestoneId>,
    ): Map<UserMilestoneId, DbUserMilestone> {
        val userTokens = entityKeys.mapToSet { it.userToken }
        val retailerMilestones = entityKeys.mapToSet { it.retailerMilestone }
        return session.createYawnCriteria(DbUserMilestoneTable) { milestones ->
            addIn(milestones.cid.userToken, userTokens)
            addIn(milestones.cid.retailerMilestone, retailerMilestones)
        }.list()
            .associateBy { UserMilestoneId(it.cid.userToken, it.cid.retailerMilestone) }
            .filterKeys { it in entityKeys }
    }
}
