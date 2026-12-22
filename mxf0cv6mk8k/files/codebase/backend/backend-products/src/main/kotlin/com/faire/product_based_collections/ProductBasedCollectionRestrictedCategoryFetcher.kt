package com.faire.product_based_collections

import com.faire.address.Country
import com.faire.brand.restrictions.BrandCategoryRestrictionsValidator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapToSet
import com.faire.core.cache.WireCache
import com.faire.core.cache.getBrand
import com.faire.persistence.Transactor
import com.faire.restricted_products.TaxonomyRestrictionKeyV3
import com.faire.restricted_products.TaxonomyRestrictionV3DataProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductBasedCollectionRestrictedCategoryFetcher @Inject constructor(
    private val transactor: Transactor,
    private val wireCache: WireCache,
    private val taxonomyRestrictionV3DataProvider: TaxonomyRestrictionV3DataProvider,
    private val brandCategoryRestrictionsValidator: BrandCategoryRestrictionsValidator,
) {
    fun getCategoryRestrictedTaxonomyTypeTokens(brandToken: Token<BRAND>, retailerCountry: Country): Set<Token<TAXONOMY_TYPE>> {
        if (brandCategoryRestrictionsValidator.isExemptFromCategoryRestrictions(brandToken)) return setOf()

        val brand = wireCache.getBrand(brandToken.id)
        val brandShipsFromCountry = Country.fromIsoCode(brand.shipsFromCountry) ?: return setOf()

        // If brand ships from the same country as the retailer, no category restrictions apply
        if (brandShipsFromCountry == retailerCountry) return setOf()

        val taxonomyTypeTokens = transactor.callReplicaReadOnly { session ->
            ProductBasedCollectionItemQueries.getAllTaxonomyTypesForBrand(session, brandToken)
        }

        if (taxonomyTypeTokens.isEmpty()) return setOf()

        val restrictionKeys = taxonomyTypeTokens.mapToSet { TaxonomyRestrictionKeyV3(it, retailerCountry) }
        val restrictions = taxonomyRestrictionV3DataProvider.getByKeys(restrictionKeys)

        return restrictions.asSequence()
            .filter { (_, value) ->
                value.isBlocked &&
                    brandShipsFromCountry !in value.exemptedCountries &&
                    (value.restrictedCountries.isEmpty() || brandShipsFromCountry in value.restrictedCountries)
            }
            .mapToSet { it.key.taxonomyToken }
    }
}
