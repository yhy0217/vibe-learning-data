package com.faire.brand.seams

import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.proto.data.UserMilestone
import com.faire.proto.data.UserMilestone.RetailerMilestone

interface BrandPageRetailerMilestonesFetcher {
    /**
     * The user's rows for [milestones], read from a replica. A milestone the user has never hit has no row.
     * Callers may only rely on `retailerMilestone`, `count` and `createdAt`: `updatedAt` can be the time the row was
     * last written rather than the time the milestone last changed.
     */
    fun getRetailerMilestones(
        userToken: Token<USER>,
        milestones: List<RetailerMilestone>,
    ): List<UserMilestone>
}
