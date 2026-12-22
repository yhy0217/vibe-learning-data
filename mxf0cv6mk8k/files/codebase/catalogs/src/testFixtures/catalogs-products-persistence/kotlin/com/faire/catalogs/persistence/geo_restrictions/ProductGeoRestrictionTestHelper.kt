package com.faire.catalogs.persistence.geo_restrictions

import com.faire.address.Country
import com.faire.catalogs.persistence.geo_restrictions.entities.DbProductGeoRestriction
import com.faire.catalogs.persistence.geo_restrictions.queries.ProductGeoRestrictionQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.Transactor
import com.faire.proto.data.StateOrProvince
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Test helper for creating product geo restrictions in tests.
 */
@Singleton
class ProductGeoRestrictionTestHelper @Inject internal constructor(
    private val factory: DbProductGeoRestriction.Factory,
    private val transactor: Transactor,
) {
    fun createCountryRestriction(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        country: Country,
        isActive: Boolean = true,
    ) {
        transactor.callPrimary { session ->
            factory.createForCountry(
                session = session,
                productToken = productToken,
                brandToken = brandToken,
                country = country,
                isActive = isActive,
            )
        }
    }

    fun createStateRestriction(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        country: Country,
        stateOrProvince: StateOrProvince,
        isActive: Boolean = true,
    ) {
        transactor.callPrimary { session ->
            factory.createForStateOrProvince(
                session = session,
                productToken = productToken,
                brandToken = brandToken,
                country = country,
                stateOrProvince = stateOrProvince,
                isActive = isActive,
            )
        }
    }

    /**
     * Returns a map of (country, stateOrProvince) to restriction ID for all active restrictions.
     */
    fun getActiveRestrictionIds(
        productToken: Token<PRODUCT>,
    ): Map<Pair<Country, StateOrProvince?>, String> {
        return transactor.callPrimaryReadOnly { session ->
            ProductGeoRestrictionQueries.findActiveByProductToken(session, productToken)
                .associate { restriction ->
                    (restriction.country to restriction.stateOrProvince) to restriction.id.toString()
                }
        }
    }
}
