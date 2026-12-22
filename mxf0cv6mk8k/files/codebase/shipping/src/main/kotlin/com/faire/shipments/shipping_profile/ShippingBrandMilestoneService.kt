package com.faire.shipments.shipping_profile

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.UserMilestone.BrandMilestone
import com.faire.shipments.backend_views.ShippingBrandMilestoneViewQueries
import com.faire.shipping.persistence.entities.DbShippingBrandMilestoneTable
import jakarta.inject.Inject

class ShippingBrandMilestoneService @Inject internal constructor(
    private val transactor: Transactor,
) {
    fun getBrandMilestone(
        brandToken: Token<BRAND>,
        milestone: BrandMilestone,
    ): Long? {
        return transactor.callReplicaReadOnly { session ->
            if (session.isCockroachDB()) {
                session.createYawnCriteria(DbShippingBrandMilestoneTable) { brandMilestone ->
                    addEq(brandMilestone.brandToken, brandToken)
                    addEq(brandMilestone.brandMilestone, milestone)
                }.uniqueResult()?.count
            } else {
                ShippingBrandMilestoneViewQueries.getBrandMilestoneByBrandAndType(
                    session = session,
                    brandToken = brandToken,
                    brandMilestone = milestone,
                )?.count
            }
        }
    }
}
