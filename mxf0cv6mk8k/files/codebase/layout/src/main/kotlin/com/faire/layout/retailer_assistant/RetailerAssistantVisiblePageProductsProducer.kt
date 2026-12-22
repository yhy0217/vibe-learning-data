package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.layout.retailer_assistant.RetailerAssistantBrandRestrictionsProducer.BrandRetailerRestrictions
import com.faire.layout.retailer_assistant.RetailerAssistantPageProductsProducer.PageProducts
import com.faire.layout.retailer_assistant.RetailerAssistantProductRestrictionsProducer.ProductRetailerRestrictions
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.RetailerRestriction
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

/**
 * Enforces Class 3 (Invisible) restriction filtering for products: keeps only products whose owning
 * brand and product-level restrictions were both explicitly evaluated as empty. Fails closed by
 * dropping products when either restriction map is unresolved (`null`), lacks an entry for the
 * brand or product, or reports any restriction. Products of exclusivity-only brands (Class 2)
 * remain visible here and carry the brand's `exclusivity.blockingState` in the response.
 */
@Singleton
@RunOnRequestThread
internal class RetailerAssistantVisiblePageProductsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        @PageProducts pageProductsByToken: Map<Token<PRODUCT>, RetailerAssistantPageProduct>,
        @BrandRetailerRestrictions brandRestrictionsByBrandToken: Map<Token<BRAND>, List<RetailerRestriction>>?,
        @ProductRetailerRestrictions productRestrictionsByProductToken: Map<Token<PRODUCT>, List<RetailerRestriction>>?,
    ): Map<Token<PRODUCT>, RetailerAssistantPageProduct> {
        if (brandRestrictionsByBrandToken == null || productRestrictionsByProductToken == null) {
            return mapOf()
        }
        return pageProductsByToken.filter { (productToken, pageProduct) ->
            val brandToken = pageProduct.product.brandToken?.toToken<BRAND>()
            brandToken != null &&
                brandRestrictionsByBrandToken[brandToken]?.isEmpty() == true &&
                productRestrictionsByProductToken[productToken]?.isEmpty() == true
        }
    }

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    @Target(AnnotationTarget.VALUE_PARAMETER)
    annotation class VisiblePageProducts
}
