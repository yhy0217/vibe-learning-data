package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.retailer_assistant.RetailerAssistantProductRestrictionInputsProducer.ProductRestrictionInputs
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.RetailerRestrictionData
import com.faire.retailers.restrictions.RetailerRestrictionService
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerAssistantCategoryProductRestrictionsProducer @Inject constructor(
    private val retailerRestrictionService: RetailerRestrictionService,
) : Producer {
    @Produces
    fun produces(inputs: ProductRestrictionInputs?): Map<Token<PRODUCT>, RetailerRestrictionData>? {
        if (inputs == null) return null
        if (inputs.productToShipsFromCountry.isEmpty()) return mapOf()

        return retailerRestrictionService.getRetailerRestrictionForProducts(
            retailerCountry = inputs.retailerCountry,
            productToShipsFromCountry = inputs.productToShipsFromCountry,
            shouldLogMisses = false,
        )
    }
}
