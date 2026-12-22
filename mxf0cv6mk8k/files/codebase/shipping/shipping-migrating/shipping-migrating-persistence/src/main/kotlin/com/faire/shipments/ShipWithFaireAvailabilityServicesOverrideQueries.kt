package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shipments.backend_views.DbShippingShipWithFaireAvailabilityServicesOverrideView
import com.faire.shipments.backend_views.DbShippingShipWithFaireAvailabilityServicesOverrideViewTable

object ShipWithFaireAvailabilityServicesOverrideQueries {
    fun findActiveByBrandToken(
        session: ReadSession,
        brandToken: Token<TokenType.BRAND>,
    ): List<DbShippingShipWithFaireAvailabilityServicesOverrideView> {
        return session.createYawnCriteria(DbShippingShipWithFaireAvailabilityServicesOverrideViewTable) { override ->
            addEq(override.brandToken, brandToken)
            addIsNull(override.deletedAt)
        }.list()
    }
}
