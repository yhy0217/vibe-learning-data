package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.UserMilestone

internal object ShippingBrandMilestoneViewQueries {
    fun getBrandMilestoneByBrandAndType(
        session: ReadSession,
        brandToken: Token<BRAND>,
        brandMilestone: UserMilestone.BrandMilestone,
    ): DbShippingBrandMilestoneView? {
        return session.createYawnCriteria(DbShippingBrandMilestoneViewTable) { milestone ->
            val brands = join(milestone.brand)
            addEq(milestone.brandMilestone, brandMilestone)
            addEq(brands.token, brandToken)
        }.uniqueResult()
    }
}
