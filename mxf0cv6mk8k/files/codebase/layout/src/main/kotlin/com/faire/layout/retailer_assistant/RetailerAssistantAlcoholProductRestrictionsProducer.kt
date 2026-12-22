package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.retailer_assistant.RetailerAssistantProductRestrictionInputsProducer.ProductRestrictionInputs
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.restricted_products.AlcoholProductUtils
import com.faire.retailers.restrictions.toAlcoholProductUtilsProduct
import com.faire.shipments.data.ShippingCostAddressData
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

@Singleton
internal class RetailerAssistantAlcoholProductRestrictionsProducer @Inject constructor(
    private val alcoholProductUtils: AlcoholProductUtils,
) : Producer {
    @Produces
    fun produces(
        inputs: ProductRestrictionInputs?,
        shipToAddress: ShippingCostAddressData?,
    ): Set<Token<PRODUCT>>? {
        if (inputs == null) return null
        if (inputs.productToShipsFromCountry.isEmpty()) return setOf()

        val shippingCountry = shipToAddress?.country ?: inputs.retailerShippingCountry
        val alcoholProducts = Array(inputs.productToShipsFromCountry.size) { index ->
            inputs.productToShipsFromCountry[index].first.toAlcoholProductUtilsProduct()
        }
        return alcoholProductUtils.areProductsRestrictedForSessionOrder(
            retailerCountry = inputs.retailerCountry,
            shippingCountry = shippingCountry,
            products = alcoholProducts,
        ).filterValues { it }.keys
    }

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    @Target(AnnotationTarget.VALUE_PARAMETER)
    annotation class AlcoholRestrictedProducts
}
