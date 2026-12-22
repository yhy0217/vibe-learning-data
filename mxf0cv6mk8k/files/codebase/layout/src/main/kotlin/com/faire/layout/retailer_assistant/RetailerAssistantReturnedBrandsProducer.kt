package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.layout.retailer_assistant.RetailerAssistantActiveBrandsProducer.ActiveBrands
import com.faire.layout.retailer_assistant.RetailerAssistantBrandRestrictionsProducer.BrandRetailerRestrictions
import com.faire.layout.retailer_assistant.RetailerAssistantVisiblePageProductsProducer.VisiblePageProducts
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.data.RetailerRestriction
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves the brands to enrich and return (Classes 1 and 2): owning brands of visible products
 * plus explicitly requested active brands, keeping only brands whose non-dismissible brand
 * restrictions were explicitly evaluated as empty (failing closed when brand restrictions are
 * unresolved or missing an entry, and dropping Class 3 brands even if also exclusivity-blocked).
 * Reading `@VisiblePageProducts` prevents unrequested parent brands from leaking when all of their
 * requested products were dropped due to product-level restrictions.
 */
@Singleton
@RunOnRequestThread
internal class RetailerAssistantReturnedBrandsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        request: BatchFetchRetailerAssistantProductsAndBrandsRequest,
        @ActiveBrands activeBrandsByToken: Map<Token<BRAND>, LayoutBrand>,
        @BrandRetailerRestrictions brandRestrictionsByBrandToken: Map<Token<BRAND>, List<RetailerRestriction>>?,
        @VisiblePageProducts visiblePageProductsByToken: Map<Token<PRODUCT>, RetailerAssistantPageProduct>,
    ): List<LayoutBrand> {
        if (request.includeBrands == false || brandRestrictionsByBrandToken == null) {
            return listOf()
        }
        val returnedBrandTokens = visiblePageProductsByToken.values
            .mapNotNullToSet { it.product.brandToken?.toToken<BRAND>() } +
            request.brandTokens.mapToSet { it.toToken<BRAND>() }
        return activeBrandsByToken.entries.mapNotNull { (brandToken, brand) ->
            brand.takeIf {
                brandToken in returnedBrandTokens &&
                    brandRestrictionsByBrandToken[brandToken]?.isEmpty() == true
            }
        }
    }
}
