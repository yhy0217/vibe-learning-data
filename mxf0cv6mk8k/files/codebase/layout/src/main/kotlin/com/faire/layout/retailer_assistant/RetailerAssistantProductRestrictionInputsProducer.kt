package com.faire.layout.retailer_assistant

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.layout.retailer_assistant.RetailerAssistantActiveBrandsProducer.ActiveBrands
import com.faire.layout.retailers.country
import com.faire.layout.retailers.retailerToken
import com.faire.layout.retailers.shippingCountry
import com.faire.layout.toProductForRetailerRestrictionService
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.restrictions.ProductForRetailerRestrictionService
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
internal class RetailerAssistantProductRestrictionInputsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        layoutRetailer: LayoutRetailer?,
        candidatesByToken: Map<Token<PRODUCT>, LayoutProduct>,
        @ActiveBrands activeBrandsByToken: Map<Token<BRAND>, LayoutBrand>,
    ): ProductRestrictionInputs? {
        val retailerToken = layoutRetailer?.retailerToken() ?: return null
        val retailerCountry = layoutRetailer.country() ?: return null
        val productToShipsFromCountry = candidatesByToken.values.mapNotNull { product ->
            val brandToken = product.brandToken?.toToken<BRAND>() ?: return@mapNotNull null
            val brand = activeBrandsByToken[brandToken] ?: return@mapNotNull null
            product.toProductForRetailerRestrictionService() to Country.from(brand.shipsFromCountry)
        }

        return ProductRestrictionInputs(
            retailerToken = retailerToken,
            retailerCountry = retailerCountry,
            retailerShippingCountry = layoutRetailer.shippingCountry(),
            productToShipsFromCountry = productToShipsFromCountry,
        )
    }

    data class ProductRestrictionInputs(
        val retailerToken: Token<RETAILER>,
        val retailerCountry: Country,
        val retailerShippingCountry: Country?,
        val productToShipsFromCountry: List<Pair<ProductForRetailerRestrictionService, Country?>>,
    )
}
