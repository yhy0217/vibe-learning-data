package com.faire.layout.sessions

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireCache
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.BrandPreviewInformationProvider
import com.faire.core.session.BrandSessionCountryResolver
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.geoip.GeoIpProvider
import com.faire.layout.persistence.DbBrand.Companion.getBrandsByTokens
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutBrandSessionCountryResolver @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val brandPreviewInformationProvider: BrandPreviewInformationProvider,
    private val wireCache: WireCache,
    private val geoIpProvider: GeoIpProvider,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) {
    /**
     * Resolves a brand session's country from the brand's ships-from location first, rather than the audience
     * profile's based-in-first country. Null means keep the default session location.
     */
    fun resolveCountryForBrandSession(): Country? {
        val brandToken = getBrandSessionToken() ?: return null
        if (brandPreviewInformationProvider.maybeGetGeoConstraint() != null) return null

        val brand = wireCache.getBrandsByTokens(listOf(brandToken))[brandToken] ?: return null

        return resolveFromBrand(brand)
            ?: geoIpProvider.country(actionScopedRequestInformation.getIfInScope()?.ipAddress)
    }

    private fun getBrandSessionToken(): Token<BRAND>? {
        val sessionData = sessionDataProvider.get() ?: return null
        if (sessionData.isApiPartner || sessionData.retailerToken != null) return null

        return sessionData.brandOrEditAsBrandToken
    }

    private fun resolveFromBrand(brand: LayoutBrand): Country? {
        // Only the ships-from address token is available here; the inferred ships-from country is that address's
        // country whenever the address exists and no explicit ships-from country is set.
        val shipsFromAddressCountry = brand.shipsFromAddressToken?.let { Country.fromIsoCode(brand.shipsFromCountry) }
        return BrandSessionCountryResolver.resolve(
            hasOwnerUser = brand.ownerUserToken != null,
            shipsFrom = Country.fromIsoCode(brand.shipsFrom),
            shipsFromAddressCountry = shipsFromAddressCountry,
            basedIn = Country.fromIsoCode(brand.basedInCountry),
        )
    }
}
