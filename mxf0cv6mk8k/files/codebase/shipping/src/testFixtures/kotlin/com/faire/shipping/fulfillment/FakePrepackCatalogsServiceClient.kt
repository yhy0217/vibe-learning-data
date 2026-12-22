package com.faire.shipping.fulfillment

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.GetPrepacksRequest
import com.faire.catalogs.proto.GetPrepacksResponse
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesRequest
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesResponse
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.catalogs.proto.ListProductsResponse
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.test.ResettableFake
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.test.throwingProxy
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FakePrepackCatalogsServiceClient @Inject constructor() :
    CatalogsServiceClient by throwingProxy<CatalogsServiceClient>(),
    ResettableFake {
    var products: List<Product> = listOf()
    var prepacks: List<ProductCollection> = listOf()
    var fulfillmentStrategiesByOptionToken: Map<Token<PRODUCT_OPTION>, ProductOptionFulfillmentStrategy> = mapOf()

    override fun listProducts(request: ListProductsRequest): ListProductsResponse {
        return ListProductsResponse(products = products)
    }

    override fun getPrepacks(request: GetPrepacksRequest): GetPrepacksResponse {
        return GetPrepacksResponse(prepacks = prepacks)
    }

    override fun getProductOptionFulfillmentStrategies(
        request: GetProductOptionFulfillmentStrategiesRequest,
    ): GetProductOptionFulfillmentStrategiesResponse {
        val entries = request.productOptionTokens.map { rawToken ->
            val strategy = fulfillmentStrategiesByOptionToken.entries
                .firstOrNull { (token, _) -> token.id == rawToken }
                ?.value ?: ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND
            GetProductOptionFulfillmentStrategiesResponse.ProductOptionFulfillmentStrategyEntry(
                productOptionToken = rawToken,
                fulfillmentStrategy = strategy,
            )
        }
        return GetProductOptionFulfillmentStrategiesResponse(fulfillmentStrategies = entries)
    }

    override fun reset() {
        products = listOf()
        prepacks = listOf()
        fulfillmentStrategiesByOptionToken = mapOf()
    }
}
