package com.faire.shipments.shipping_profile

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

/**
 * Queries for [DbBrandShippingPreference].
 */
object BrandShippingPreferenceQueries {
    fun getBrandShippingPreferenceForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): DbBrandShippingPreference? {
        return session.createYawnCriteria(DbBrandShippingPreferenceTable) { shippingPreference ->
            addEq(shippingPreference.brandToken, brandToken)
        }.uniqueResult()
    }

    /** Fetches brand shipping preferences for multiple brands */
    fun getBrandShippingPreferencesForBrands(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, DbBrandShippingPreference> {
        if (brandTokens.isEmpty()) {
            return mapOf()
        }

        val result = mutableMapOf<Token<BRAND>, DbBrandShippingPreference>()
        for (chunk in brandTokens.chunked(250)) {
            val preferences = session.createYawnCriteria(DbBrandShippingPreferenceTable) { pref ->
                addIn(pref.brandToken, chunk.toSet())
            }.list()

            for (preference in preferences) {
                result[preference.brandToken] = preference
            }
        }
        return result
    }
}
