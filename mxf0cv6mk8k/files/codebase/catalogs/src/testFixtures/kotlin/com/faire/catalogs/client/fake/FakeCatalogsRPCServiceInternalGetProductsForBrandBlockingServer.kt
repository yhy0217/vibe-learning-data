package com.faire.catalogs.client.fake

import com.faire.catalogs.client.toInternalProduct
import com.faire.catalogs.products.getProductOptionsByProduct
import com.faire.catalogs.products.getProducts
import com.faire.catalogs.products.singleVariationMap
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceInternalGetProductsForBrandBlockingServer
import com.faire.catalogs.proto.InternalGetProductsForBrandRequest
import com.faire.catalogs.proto.InternalGetProductsForBrandResponse
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.filterIf
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.time.Clock
import com.faire.proto.data.Product.LifecycleState
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

/**
 * Fake implementation of the `InternalGetProductsForBrand` RPC.
 *
 * Missing functionality:
 * -does not support pagination, it simply returns all products for a brand (while the real version has pagination data)
 */
@Singleton
internal class FakeCatalogsRPCServiceInternalGetProductsForBrandBlockingServer @Inject constructor(
    private val clock: Clock,
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceInternalGetProductsForBrandBlockingServer {

    override fun InternalGetProductsForBrand(
        request: InternalGetProductsForBrandRequest,
    ): InternalGetProductsForBrandResponse {
        requestRecorder.recordRequestAndThrowIfSet(CatalogsRPCServiceClient::InternalGetProductsForBrand, request)

        val brandToken = request.brandToken?.toToken<BRAND>()
            ?: throw IllegalArgumentException("brandToken is required")

        val productTokens = request.productTokens.map { it.toToken<PRODUCT>() }

        val productsForBrand = serviceEventFixture.getProducts(brandToken)
            .filterIf(request.includeDeleted != true) {
                it.lifecycleState != LifecycleState.SOFT_DELETED
            }
            .filterIf(productTokens.isNotEmpty()) {
                it.token in productTokens
            }

        val limit = request.limit
        val finalProducts = if (limit != null) {
            productsForBrand.take(limit)
        } else {
            productsForBrand
        }

        val now = clock.currentDateTime()
        val internalProducts = finalProducts.map { productEvent ->
            val options = serviceEventFixture.getProductOptionsByProduct(productEvent.token)
            val variationMap = serviceEventFixture.singleVariationMap(productEvent.token)

            productEvent.toInternalProduct(options, variationMap, now)
        }

        return InternalGetProductsForBrandResponse(
            products = internalProducts,
            nextPageCursor = null,
        )
    }
}
