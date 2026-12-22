package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object BrandShippingCarrierViewQueries {

    fun getCarriersForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): List<DbShippingBrandShippingCarrierView> {
        return session.createYawnCriteria(DbShippingBrandShippingCarrierViewTable) { brandShippingCarrier ->
            addEq(brandShippingCarrier.brandToken, brandToken)
            addIsNull(brandShippingCarrier.deletedAt)
        }.list()
    }
}
