package com.faire.carts.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria

internal object BrandShippingZoneQueries {
    fun getShippingZonesByBrandCountry(
        session: ReadSession,
        brandToken: Set<Token<BRAND>>,
        country: Country,
    ): Map<Token<BRAND>, List<DbBrandShippingZone>> {
        return session.createYawnCriteria(DbBrandShippingZoneTable) { brandShippingZones ->
            val shippingRegions = join(brandShippingZones.shippingRegions)
            addIn(brandShippingZones.brand, brandToken)
            addIsNull(brandShippingZones.deletedAt)
            addEq(shippingRegions.country, country)
        }.list()
            .distinctBy { it.token }
            .groupBy { it.brand.token }
    }

    fun hasActiveShippingZoneByBrandToken(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, Boolean> {
        val brandTokensWithZones = session.createYawnProjectedCriteria(DbBrandShippingZoneTable) { brandShippingZone ->
            addIn(brandShippingZone.brandToken, brandTokens)
            addIsNull(brandShippingZone.deletedAt)

            project(brandShippingZone.brandToken)
        }.set()
        return brandTokens.associateWith { it in brandTokensWithZones }
    }
}
