package com.faire.catalogs.client.fake

import com.faire.api.requireRequestNotNull
import com.faire.catalogs.client.RequestProtosConversionExtensions.toMinimalProductOption
import com.faire.catalogs.products.singleProductOptionOrNull
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceInternalGetPotentiallyDeletedProductOptionBlockingServer
import com.faire.catalogs.proto.InternalGetPotentiallyDeletedProductOptionRequest
import com.faire.catalogs.proto.InternalGetPotentiallyDeletedProductOptionResponse
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.time.Clock
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

/**
 * Fake implementation of the `InternalGetPotentiallyDeletedProductOption` RPC.
 *
 * Missing functionality:
 * - ignores brandToken and productToken on the request (while the real implementation verifies it against the option)
 */
@Singleton
internal class FakeCatalogsRPCServiceInternalGetPotentiallyDeletedProductOptionBlockingServer @Inject constructor(
    private val clock: Clock,
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceInternalGetPotentiallyDeletedProductOptionBlockingServer {

    override fun InternalGetPotentiallyDeletedProductOption(
        request: InternalGetPotentiallyDeletedProductOptionRequest,
    ): InternalGetPotentiallyDeletedProductOptionResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsRPCServiceClient::InternalGetPotentiallyDeletedProductOption,
            request,
        )
        requireRequestNotNull(request.brandToken) { "brandToken is required." }
        requireRequestNotNull(request.productOptionToken) { "productOptionToken is required." }

        val optionToken = request.productOptionToken?.toToken<PRODUCT_OPTION>()
        val event = optionToken?.let { serviceEventFixture.singleProductOptionOrNull(it) }

        if (event == null) {
            return InternalGetPotentiallyDeletedProductOptionResponse()
        }

        val productOptionProto = event.toMinimalProductOption(clock.currentDateTime())
        return InternalGetPotentiallyDeletedProductOptionResponse(productOption = productOptionProto)
    }
}
