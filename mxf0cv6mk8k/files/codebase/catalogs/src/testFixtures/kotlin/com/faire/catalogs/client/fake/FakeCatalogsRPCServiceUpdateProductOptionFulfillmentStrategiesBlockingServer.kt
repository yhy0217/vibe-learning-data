package com.faire.catalogs.client.fake

import com.faire.catalogs.products.fulfillment.createProductOptionFulfillmentStrategy
import com.faire.catalogs.products.fulfillment.getProductOptionFulfillmentStrategyOrNull
import com.faire.catalogs.products.fulfillment.updateProductOptionFulfillmentStrategy
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServer
import com.faire.catalogs.proto.UpdateProductOptionFulfillmentStrategiesRequest
import com.faire.catalogs.proto.UpdateProductOptionFulfillmentStrategiesResponse
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

/**
 * Fake implementation of the `UpdateProductOptionFulfillmentStrategies` RPC.
 * Updates product option fulfillment strategies in the ServiceEventFixture.
 */
@Singleton
internal class FakeCatalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServer @Inject constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServer {

    override fun UpdateProductOptionFulfillmentStrategies(
        request: UpdateProductOptionFulfillmentStrategiesRequest,
    ): UpdateProductOptionFulfillmentStrategiesResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsRPCServiceClient::UpdateProductOptionFulfillmentStrategies,
            request,
        )

        // Reject empty updates
        require(request.updates.isNotEmpty()) {
            "Must provide at least one update on request."
        }

        // Check for duplicate tokens
        val duplicateOptionTokens = request.updates
            .map { it.productOptionToken }
            .groupingBy { it }
            .eachCount()
            .filter { it.value > 1 }
            .keys
        require(duplicateOptionTokens.isEmpty()) {
            "Duplicate product option token in request: ${duplicateOptionTokens.first()}"
        }

        for (update in request.updates) {
            val productOptionToken = update.productOptionToken?.toToken<PRODUCT_OPTION>()
                ?: throw IllegalArgumentException("productOptionToken is required")
            val newFulfillmentStrategy = update.fulfillmentStrategy
                ?: throw IllegalArgumentException("fulfillmentStrategy is required")

            val existingEvent = serviceEventFixture.getProductOptionFulfillmentStrategyOrNull(productOptionToken)

            // Skip if the strategy hasn't changed
            if (existingEvent?.fulfillmentStrategy == newFulfillmentStrategy) {
                continue
            }

            if (existingEvent != null) {
                serviceEventFixture.updateProductOptionFulfillmentStrategy(productOptionToken) { event ->
                    event.copy(fulfillmentStrategy = newFulfillmentStrategy)
                }
            } else {
                serviceEventFixture.createProductOptionFulfillmentStrategy(
                    productOptionToken = productOptionToken,
                    fulfillmentStrategy = newFulfillmentStrategy,
                )
            }
        }

        return UpdateProductOptionFulfillmentStrategiesResponse()
    }
}
