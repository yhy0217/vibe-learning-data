package com.faire.brands.restrictions

import com.faire.brand.restrictions.BrandRestrictionRules
import com.faire.brand.restrictions.BrandRestrictionRules.DataLoader
import com.faire.brand.restrictions.BrandRestrictions.BrandRestrictionsBrand
import com.faire.brand.restrictions.BrandRestrictions.BrandRestrictionsRetailer
import com.faire.carts.persistence.DbRetailerKnowledgeGraphBrandsTable
import com.faire.carts.persistence.ShopPreferencesQueries
import com.faire.carts.v2.CartBrandLoader
import com.faire.carts.v2.CartRetailerLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.direct.FaireDirectRelationshipFetcher
import com.faire.orders.RetailerOrderedBrandsCache
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsBrandRestrictionRulesDataLoader @Inject internal constructor(
    private val transactor: Transactor,
    private val cartBrandLoader: CartBrandLoader,
    private val cartRetailerLoader: CartRetailerLoader,
    private val faireDirectRelationshipFetcher: FaireDirectRelationshipFetcher,
    private val retailerOrderedBrandsCache: RetailerOrderedBrandsCache,
) : DataLoader {
    override fun getRetailerBrandRelationships(
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
    ): BrandRestrictionRules.RetailerBrandRelationships {
        return transactor.callReplicaReadOnly { session ->
            val relationships =
                faireDirectRelationshipFetcher.fetchBrandRelationshipsForRetailer(
                    retailerToken,
                    brandTokens,
                )

            val knowledgeGraphTokens = session.createYawnProjectedCriteria(DbRetailerKnowledgeGraphBrandsTable) { knowledgeGraphBrands ->
                addEq(knowledgeGraphBrands.retailerToken, retailerToken)
                project(knowledgeGraphBrands.brandTokens)
            }
                .uniqueResult()
                ?.mapToSet { it.toToken<BRAND>() } ?: setOf()

            val brandsWithCustomer =
                faireDirectRelationshipFetcher.fetchImplicitBrandRelationships(
                    retailerToken,
                    brandTokens,
                )

            val leanRetailer = cartRetailerLoader.loadCartRetailer(retailerToken)
            val brandsFromPreviousOrders = retailerOrderedBrandsCache.getBrandsOrderedByRetailer(
                retailerToken = retailerToken,
                lastOrderAt = leanRetailer.lastOrderAt,
            )

            BrandRestrictionRules.RetailerBrandRelationships(
                fromBrandRelationships = relationships,
                fromBrandCustomer = brandsWithCustomer,
                fromKnowledgeGraph = knowledgeGraphTokens,
                fromPreviousOrders = brandsFromPreviousOrders.intersect(brandTokens),
            )
        }
    }

    override fun getRetailer(retailerToken: Token<RETAILER>): BrandRestrictionsRetailer {
        return cartRetailerLoader.loadCartRetailer(retailerToken).toBrandRestrictionsRetailer()
    }

    @Trace
    override fun getBrands(
        brandTokens: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, BrandRestrictionsBrand> {
        return cartBrandLoader.loadCartBrands(brandTokens, allowStale = true)
            .mapValues { (_, cartBrand) -> cartBrand.toBrandRestrictionsBrand() }
    }

    @Trace
    override fun getBrandTokensEnforcingRestrictionsOnFaireDirect(brandTokens: Set<Token<BRAND>>): Set<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            ShopPreferencesQueries.findBrandsEnforcingRestrictionsOnFaireDirect(session, brandTokens)
        }
    }
}
