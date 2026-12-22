package com.faire.layout.shipments

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.persistence.BrandShippingOriginQueries
import com.faire.layout.persistence.ShippingOriginManagedBy
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves the country a brand ships from, for the Layout (PDP) service, backed by replicated data.
 *
 * Reproduces the monolith `RealShipFromAddressResolver.getShipFromCountry` fallback chain against
 * Layout replicas: default shipping origin (`brand_shipping_origins`) -> the raw brand-provided
 * `DbBrand.providedShipsFromCountry` -> `DbBrand.basedInCountry`. Returns null if none resolve.
 *
 * Uses [DbBrand.providedShipsFromCountry] (replicated from `BrandEvent.shipsFromCountry`, the raw
 * "provided by brand" column) rather than [DbBrand.shipsFromCountry] (the inferred value, which is
 * never null in production): the monolith reads the raw column, so matching it keeps dark-read parity.
 *
 * When a brand has multiple default origins, the one matching `preferredManagedBy` wins the tie-break.
 */
@Singleton
internal class LayoutShipFromCountryResolver @Inject constructor() {
    fun getShipFromCountry(
        session: ReadSession,
        brandToken: Token<BRAND>,
        preferredManagedBy: ShippingOriginManagedBy = ShippingOriginManagedBy.BRAND,
    ): Country? {
        val defaultOrigin =
            BrandShippingOriginQueries.getDefaultShippingOriginForBrand(session, brandToken, preferredManagedBy)
        if (defaultOrigin != null) {
            return defaultOrigin.shipFromCountry
        }

        val brand = BrandQueries.findByTokenOrNull(session, brandToken)
        return brand?.providedShipsFromCountry ?: brand?.basedInCountry
    }
}
