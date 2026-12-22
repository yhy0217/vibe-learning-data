package com.faire.shop_integration.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object FaireBrandShippingZoneQueries {
    fun getAllBrandShippingZones(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): List<DbFaireBrandShippingZone> {
        return session.createYawnCriteria(DbFaireBrandShippingZoneTable) { zones ->
            addEq(zones.brandToken, brandToken)
            addIsNull(zones.deletedAt)
        }.list()
    }
}
