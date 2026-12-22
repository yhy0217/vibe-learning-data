package com.faire.catalogs.client.fake

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.getProductOptionsByProduct
import com.faire.catalogs.products.getProducts
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceFindEligibleProductBlockingServer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.session.SessionDataProvider
import com.faire.proto.data.FindEligibleProductRequest
import com.faire.proto.data.FindEligibleProductResponse
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.SearchEligibleProductsResponse.ProductDetail
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
class FakeCatalogsRPCServiceFindEligibleProductBlockingServer @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
    private val sessionDataProvider: SessionDataProvider,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceFindEligibleProductBlockingServer {

    override fun FindEligibleProduct(request: FindEligibleProductRequest): FindEligibleProductResponse {
        requestRecorder.recordRequestAndThrowIfSet(CatalogsRPCServiceClient::FindEligibleProduct, request)

        val brandToken = checkNotNull(sessionDataProvider.get()?.brandToken) { "No brand token in session" }

        val productToken = request.productToken?.toToken<PRODUCT>()
        val gtin = request.gtin

        // Validate that exactly one of productToken or gtin is provided
        require((productToken != null) xor (gtin != null)) { "`productToken` xor `gtin` is required" }

        val product = if (productToken != null) {
            findProductByToken(brandToken, productToken)
        } else {
            findProductByGtin(brandToken, gtin!!)
                ?: findProductBySkuFallback(brandToken, gtin)
        } ?: throw notFound()

        val productDetail = product.toMinimalProductDetail(serviceEventFixture)

        return FindEligibleProductResponse(
            product = productDetail,
            productOptionAvailableInventory = mapOf(), // Not implemented in fake
        )
    }

    private fun findProductByToken(brandToken: Token<BRAND>, productToken: Token<PRODUCT>): ProductEvent? {
        return serviceEventFixture.getProducts(brandToken)
            .firstOrNull { it.token == productToken }
    }

    private fun findProductByGtin(brandToken: Token<BRAND>, gtin: String): ProductEvent? {
        return serviceEventFixture.getProducts(brandToken)
            .firstOrNull { product ->
                serviceEventFixture.getProductOptionsByProduct(product.token)
                    .any { option ->
                        val optionGtin = option.globalTradeItemNumber?.code
                        optionGtin == gtin ||
                            // Handle leading zeros in GTIN matching
                            (optionGtin != null && gtin.padStart(optionGtin.length, '0') == optionGtin) ||
                            (optionGtin != null && optionGtin.padStart(gtin.length, '0') == gtin)
                    }
            }
    }

    private fun findProductBySkuFallback(brandToken: Token<BRAND>, scannedValue: String): ProductEvent? {
        return serviceEventFixture.getProducts(brandToken)
            .firstOrNull { product ->
                serviceEventFixture.getProductOptionsByProduct(product.token)
                    .any { option -> option.brandCode == scannedValue && option.lifecycleState != SOFT_DELETED }
            }
    }
}

/**
 * Create a minimal ProductDetail from a ProductEvent.
 * Based on the SearchEligibleProducts fake server implementation.
 */
private fun ProductEvent.toMinimalProductDetail(serviceEventFixture: ServiceEventFixture): ProductDetail {
    val optionEvents = serviceEventFixture.getProductOptionsByProduct(token)
    // Note: For simplicity in the fake, we're not implementing variation map fetching
    // In real usage, this would be populated correctly
    return ProductDetail(
        productToken = token.id,
        productName = name,
        optionDetails = optionEvents.map { option ->
            ProductDetail.OptionDetail(
                productOptionToken = option.token.id,
                name = option.name,
                prices = option.prices.map { price ->
                    ProductDetail.Price(
                        geoConstraint = price.geoConstraint,
                        wholesalePrice = price.wholesalePrice,
                        retailPrice = price.retailPrice,
                        wholesalePromoPrice = price.wholesalePromoPrice,
                    )
                },
                variations = option.productVariations.map { variation ->
                    ProductVariation(
                        name = variation.name,
                        value_ = variation.value,
                    )
                },
            )
        },
        variationMap = null, // Simplified for fake implementation
    )
}
