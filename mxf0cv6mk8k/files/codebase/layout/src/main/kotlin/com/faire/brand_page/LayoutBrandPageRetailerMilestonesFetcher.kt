package com.faire.brand_page

import com.faire.brand.seams.BrandPageRetailerMilestonesFetcher
import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.cache.WireAdapter
import com.faire.layout.persistence.UserMilestoneQueries
import com.faire.persistence.Transactor
import com.faire.proto.data.UserMilestone
import com.faire.proto.data.UserMilestone.RetailerMilestone
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutBrandPageRetailerMilestonesFetcher @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : BrandPageRetailerMilestonesFetcher {
    override fun getRetailerMilestones(
        userToken: Token<USER>,
        milestones: List<RetailerMilestone>,
    ): List<UserMilestone> {
        return transactor.callReplicaReadOnly { session ->
            UserMilestoneQueries.getRetailerMilestones(session, userToken, milestones).map { wireAdapter.toWire(it) }
        }
    }
}
