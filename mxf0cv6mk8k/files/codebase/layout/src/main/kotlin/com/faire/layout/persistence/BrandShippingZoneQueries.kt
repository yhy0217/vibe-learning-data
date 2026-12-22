package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object BrandShippingZoneQueries {
    fun getShippingZonesByBrandCountry(
        session: ReadSession,
        brandToken: Set<Token<BRAND>>,
        country: Country,
    ): Map<Token<BRAND>, List<DbBrandShippingZone>> {
        return session.createYawnCriteria(DbBrandShippingZoneTable) { brandShippingZones ->
            val regions = join(brandShippingZones.shippingRegions)
            addIn(brandShippingZones.brand, brandToken)
            addEq(regions.country, country)
            addIsNull(brandShippingZones.deletedAt)
        }.list()
            .groupBy { it.brand.token }
    }
}
