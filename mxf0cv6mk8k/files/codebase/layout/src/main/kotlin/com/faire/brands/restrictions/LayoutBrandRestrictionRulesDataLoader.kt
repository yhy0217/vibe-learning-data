package com.faire.brands.restrictions

import com.faire.brand.ActiveLayoutBrandsCache
import com.faire.brand.restrictions.BrandRestrictionRules
import com.faire.brand.restrictions.BrandRestrictionRules.DataLoader
import com.faire.brand.restrictions.BrandRestrictions.BrandRestrictionsBrand
import com.faire.brand.restrictions.BrandRestrictions.BrandRestrictionsRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.direct.FaireDirectRelationshipFetcher
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.persistence.ShopPreferencesQueries
import com.faire.layout.restrictions.fromLayoutBrand
import com.faire.layout.restrictions.fromRetailer
import com.faire.orders.RetailerOrderedBrandsCache
import com.faire.persistence.Transactor
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutBrandRestrictionRulesDataLoader @Inject internal constructor(
    private val transactor: Transactor,
    private val faireDirectRelationshipFetcher: FaireDirectRelationshipFetcher,
    private val retailerOrderedBrandsCache: RetailerOrderedBrandsCache,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val activeLayoutBrandsCache: ActiveLayoutBrandsCache,
) : DataLoader {
    override fun getRetailerBrandRelationships(
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
    ): BrandRestrictionRules.RetailerBrandRelationships {
        val relationships =
            faireDirectRelationshipFetcher.fetchBrandRelationshipsForRetailer(
                retailerToken,
                brandTokens,
            )

        val brandsWithCustomer =
            faireDirectRelationshipFetcher.fetchImplicitBrandRelationships(
                retailerToken,
                brandTokens,
            )

        val layoutRetailer = layoutEntitiesProvider.getLayoutRetailer(retailerToken)
        val brandsFromPreviousOrders = retailerOrderedBrandsCache.getBrandsOrderedByRetailer(
            retailerToken = retailerToken,
            lastOrderAt = layoutRetailer?.lastOrderedAtMillis,
        )

        return BrandRestrictionRules.RetailerBrandRelationships(
            fromBrandRelationships = relationships,
            fromBrandCustomer = brandsWithCustomer,
            fromKnowledgeGraph = setOf(), // Layout does not replicate knowledge graph data
            fromPreviousOrders = brandsFromPreviousOrders.intersect(brandTokens),
        )
    }

    override fun getRetailer(retailerToken: Token<RETAILER>): BrandRestrictionsRetailer {
        val layoutRetailer = layoutEntitiesProvider.getLayoutRetailer(retailerToken)
        return if (layoutRetailer != null) {
            BrandRestrictionsRetailer.fromRetailer(layoutRetailer)
        } else {
            BrandRestrictionsRetailer(
                token = retailerToken,
                bestAddressState = null,
                bestAddressCountry = null,
                country = null,
                onlineOnly = null,
                socialSeller = null,
                isReseller = null,
                lastOrderAt = null,
            )
        }
    }

    @Trace
    override fun getBrands(
        brandTokens: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, BrandRestrictionsBrand> {
        return activeLayoutBrandsCache.getLayoutBrands(brandTokens.toSet())
            .mapValues { (_, layoutBrand) -> BrandRestrictionsBrand.fromLayoutBrand(layoutBrand) }
    }

    @Trace
    override fun getBrandTokensEnforcingRestrictionsOnFaireDirect(brandTokens: Set<Token<BRAND>>): Set<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            ShopPreferencesQueries.findBrandsEnforcingRestrictionsOnFaireDirect(session, brandTokens)
        }
    }
}
