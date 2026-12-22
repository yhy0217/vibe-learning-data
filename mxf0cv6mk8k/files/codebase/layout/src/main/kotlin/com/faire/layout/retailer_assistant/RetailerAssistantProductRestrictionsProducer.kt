package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.retailer_assistant.RetailerAssistantAlcoholProductRestrictionsProducer.AlcoholRestrictedProducts
import com.faire.layout.retailer_assistant.RetailerAssistantProductRestrictionInputsProducer.ProductRestrictionInputs
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.product_restrictions.ProductGeoRestrictionRules.ProductGeoRestrictionData
import com.faire.proto.data.RetailerRestriction
import com.faire.proto.data.RetailerRestrictionData
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

/**
 * Combines non-dismissible product-level restrictions (category `PRODUCT_BANNED`, alcohol
 * `PRODUCT_BANNED`, and product geo `PRODUCT_REGION_BANNED`) evaluated concurrently across
 * active-brand candidate products.
 *
 * Returns `null` when the retailer or its country cannot be resolved so downstream producers fail
 * closed and hide all products rather than skipping restriction checks. When resolved, returns an
 * entry for every evaluated product; only an empty list clears a product as visible.
 */
@Singleton
@RunOnRequestThread
internal class RetailerAssistantProductRestrictionsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        inputs: ProductRestrictionInputs?,
        categoryRestrictionsByProduct: Map<Token<PRODUCT>, RetailerRestrictionData>?,
        @AlcoholRestrictedProducts alcoholRestrictedProductTokens: Set<Token<PRODUCT>>?,
        geoRestrictionsByProductToken: Map<Token<PRODUCT>, List<ProductGeoRestrictionData>>?,
    ): Map<Token<PRODUCT>, List<RetailerRestriction>>? {
        if (
            inputs == null ||
            categoryRestrictionsByProduct == null ||
            alcoholRestrictedProductTokens == null ||
            geoRestrictionsByProductToken == null
        ) {
            return null
        }
        if (inputs.productToShipsFromCountry.isEmpty()) {
            return mapOf()
        }

        return inputs.productToShipsFromCountry.associate { (product, _) ->
            val restrictions = buildSet {
                categoryRestrictionsByProduct[product.token]
                    ?.restriction
                    ?.takeIf { it != RetailerRestriction.RETAILER_RESTRICTION_UNKNOWN }
                    ?.let(::add)
                if (product.token in alcoholRestrictedProductTokens) {
                    add(RetailerRestriction.PRODUCT_BANNED)
                }
                if (!geoRestrictionsByProductToken[product.token].isNullOrEmpty()) {
                    add(RetailerRestriction.PRODUCT_REGION_BANNED)
                }
            }.toList()
            product.token to restrictions
        }
    }

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    @Target(AnnotationTarget.VALUE_PARAMETER)
    annotation class ProductRetailerRestrictions
}
