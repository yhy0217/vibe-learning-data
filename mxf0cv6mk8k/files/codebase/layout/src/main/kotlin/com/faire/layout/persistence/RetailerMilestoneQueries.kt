package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.UserMilestone
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.project.YawnProjection
import org.joda.time.DateTime

object RetailerMilestoneQueries {

    fun hasRetailerMilestone(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        retailerMilestone: UserMilestone.RetailerMilestone,
    ): Boolean {
        return retailerMilestoneCriteria(session, retailerToken, retailerMilestone).exists()
    }

    fun getRetailerMilestones(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        retailerMilestones: Collection<UserMilestone.RetailerMilestone>,
    ): Set<LayoutMilestoneData> {
        return session.createYawnProjectedCriteria(DbRetailerMilestoneTable) { milestones ->
            addEq(milestones.cid.retailerToken, retailerToken)
            addIn(milestones.cid.retailerMilestone, retailerMilestones)
            project(
                LayoutMilestoneDataProjection.create(
                    retailerMilestone = milestones.cid.retailerMilestone,
                    createdAt = milestones.createdAt,
                    countUpdatedAt = milestones.countUpdatedAt,
                    count = milestones.count,
                ),
            )
        }
            .set()
    }

    private fun retailerMilestoneCriteria(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        retailerMilestone: UserMilestone.RetailerMilestone,
    ): EntityYawnQueryBuilder<DbRetailerMilestone, DbRetailerMilestoneTableDefType> {
        return session.createYawnCriteria(DbRetailerMilestoneTable) { milestones ->
            addEq(milestones.cid.retailerToken, retailerToken)
            addEq(milestones.cid.retailerMilestone, retailerMilestone)
        }
    }
}

@YawnProjection
data class LayoutMilestoneData(
    val retailerMilestone: UserMilestone.RetailerMilestone,
    val createdAt: DateTime,
    val countUpdatedAt: DateTime?,
    val count: Long,
)
