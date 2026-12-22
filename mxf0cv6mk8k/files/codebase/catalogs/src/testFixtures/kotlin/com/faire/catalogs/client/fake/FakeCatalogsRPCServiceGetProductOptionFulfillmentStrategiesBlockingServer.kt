package com.faire.catalogs.client.fake

import com.faire.catalogs.products.fulfillment.getProductOptionFulfillmentStrategyOrNull
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceGetProductOptionFulfillmentStrategiesBlockingServer
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesRequest
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesResponse
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

/**
 * Fake implementation of the `GetProductOptionFulfillmentStrategies` RPC.
 * Retrieves product option fulfillment strategies from the ServiceEventFixture.
 */
@Singleton
internal class FakeCatalogsRPCServiceGetProductOptionFulfillmentStrategiesBlockingServer @Inject constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceGetProductOptionFulfillmentStrategiesBlockingServer {

    override fun GetProductOptionFulfillmentStrategies(
        request: GetProductOptionFulfillmentStrategiesRequest,
    ): GetProductOptionFulfillmentStrategiesResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsRPCServiceClient::GetProductOptionFulfillmentStrategies,
            request,
        )

        val entries = request.productOptionTokens.map { tokenString ->
            val productOptionToken = tokenString.toToken<PRODUCT_OPTION>()
            val event = serviceEventFixture.getProductOptionFulfillmentStrategyOrNull(productOptionToken)

            GetProductOptionFulfillmentStrategiesResponse.ProductOptionFulfillmentStrategyEntry(
                productOptionToken = tokenString,
                fulfillmentStrategy = event?.fulfillmentStrategy
                    ?: ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND,
            )
        }

        return GetProductOptionFulfillmentStrategiesResponse(fulfillmentStrategies = entries)
    }
}
