package com.faire.catalogs.client.fake

import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.proto.BulkUpdateProductLifecycleStateRequest
import com.faire.catalogs.proto.BulkUpdateProductLifecycleStateResponse
import com.faire.catalogs.proto.CatalogsRPCServiceBulkUpdateProductsLifecycleStateBlockingServer
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
internal class FakeCatalogsRPCServiceBulkUpdateProductsLifecycleStateBlockingServer @Inject constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceBulkUpdateProductsLifecycleStateBlockingServer {
    override fun BulkUpdateProductsLifecycleState(
        request: BulkUpdateProductLifecycleStateRequest,
    ): BulkUpdateProductLifecycleStateResponse {
        // Record request (and possibly throw) to allow tests to inspect calls.
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsRPCServiceClient::BulkUpdateProductsLifecycleState,
            request,
        )

        for (update in request.updates) {
            val productToken = update.productToken
            val lifecycleState = update.lifecycleState
            if (productToken != null && lifecycleState != null) {
                serviceEventFixture.updateProduct(productToken.toToken()) {
                    it.copy(lifecycleState = lifecycleState)
                }
            }
        }
        return BulkUpdateProductLifecycleStateResponse()
    }
}
