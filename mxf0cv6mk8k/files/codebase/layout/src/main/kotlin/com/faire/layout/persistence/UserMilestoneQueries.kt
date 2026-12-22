package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.UserMilestone
import com.faire.users.AccountUserStatus

internal object UserMilestoneQueries {
    fun getRetailerMilestones(
        session: ReadSession,
        userToken: Token<USER>,
        retailerMilestones: Collection<UserMilestone.RetailerMilestone>,
    ): List<DbUserMilestone> {
        return session.createYawnCriteria(DbUserMilestoneTable) { milestones ->
            addEq(milestones.cid.userToken, userToken)
            addIn(milestones.cid.retailerMilestone, retailerMilestones)
        }.list()
    }

    fun getRetailerMilestoneWithMaxCount(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        retailerMilestone: UserMilestone.RetailerMilestone,
    ): DbUserMilestone? {
        val activeUserTokens = session.createYawnProjectedCriteria(DbAccountUserTable) { accountUsers ->
            addEq(accountUsers.retailerToken, retailerToken)
            addEq(accountUsers.status, AccountUserStatus.ACTIVE)
            project(accountUsers.userToken)
        }.list().filterNotNull().toSet()

        if (activeUserTokens.isEmpty()) return null

        return session.createYawnCriteria(DbUserMilestoneTable) { milestones ->
            addIn(milestones.cid.userToken, activeUserTokens)
            addEq(milestones.cid.retailerMilestone, retailerMilestone)
        }.maxBy { count }
    }
}
