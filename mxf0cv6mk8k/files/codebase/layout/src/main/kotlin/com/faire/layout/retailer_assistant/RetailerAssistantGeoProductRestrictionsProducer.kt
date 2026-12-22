package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.retailer_assistant.RetailerAssistantProductRestrictionInputsProducer.ProductRestrictionInputs
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_restrictions.ProductGeoRestrictionRules
import com.faire.product_restrictions.ProductGeoRestrictionRules.ProductGeoRestrictionData
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerAssistantGeoProductRestrictionsProducer @Inject constructor(
    private val productGeoRestrictionRules: ProductGeoRestrictionRules,
) : Producer {
    @Produces
    fun produces(inputs: ProductRestrictionInputs?): Map<Token<PRODUCT>, List<ProductGeoRestrictionData>>? {
        if (inputs == null) return null
        if (inputs.productToShipsFromCountry.isEmpty()) return mapOf()

        return productGeoRestrictionRules.getProductGeoRestrictionDataForRetailer(
            retailerToken = inputs.retailerToken,
            productToBrandMap = inputs.productToShipsFromCountry.associate { (product, _) ->
                product.token to product.brandToken
            },
        )
    }
}
