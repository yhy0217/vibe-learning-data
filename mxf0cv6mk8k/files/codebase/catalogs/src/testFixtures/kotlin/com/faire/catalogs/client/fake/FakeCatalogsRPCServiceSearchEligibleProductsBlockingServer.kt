package com.faire.catalogs.client.fake

import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.getProductOptionsByProduct
import com.faire.catalogs.products.getProducts
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceSearchEligibleProductsBlockingServer
import com.faire.catalogs.proto.InternalSearchEligibleProductsRequest
import com.faire.catalogs.proto.InternalSearchEligibleProductsResponse
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.proto.data.SearchEligibleProductsResponse.ProductDetail
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
class FakeCatalogsRPCServiceSearchEligibleProductsBlockingServer @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceSearchEligibleProductsBlockingServer {

    private var productsToReturn: List<Token<PRODUCT>>? = null

    override fun SearchEligibleProducts(
        request: InternalSearchEligibleProductsRequest,
    ): InternalSearchEligibleProductsResponse {
        requestRecorder.recordRequestAndThrowIfSet(CatalogsRPCServiceClient::SearchEligibleProducts, request)
        val productsToReturn = productsToReturn
        val query = request.query

        val products = serviceEventFixture.getProducts(request.brandToken!!.toToken())
            .asSequence()
            .filter { product ->
                if (productsToReturn != null) {
                    product.token in productsToReturn
                } else if (query != null) {
                    // Note: the query should also match option names and SKUs, but for the fake we just
                    // match product names
                    product.name.contains(query, ignoreCase = true)
                } else {
                    true
                }
            }
            .map { it.toMinimalProductDetail() }
            .toList()

        return InternalSearchEligibleProductsResponse(
            products = products,
            totalCount = products.size.toLong(),
        )
    }

    /**
     * Set what products future searches will return.
     */
    fun setProductsToReturn(productTokens: List<Token<PRODUCT>>) {
        productsToReturn = productTokens
    }

    /**
     * Create a minimal ProductDetail for a ProductEvent.
     * As of 2025-07-22, only one test calls this fake and it only cares about the options.prices,
     * so that is the only field we set. (Plus tokens and names for easier debugging.)
     * The full conversion code is in ProductDetailConverter, but we don't want to support all of it.
     */
    private fun ProductEvent.toMinimalProductDetail(): ProductDetail {
        val optionEvents = serviceEventFixture.getProductOptionsByProduct(token)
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
                )
            },
        )
    }
}
