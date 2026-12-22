package com.faire.catalogs.client.fake

import com.faire.catalogs.products.updatePrepack
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceInternalBulkDeletePrepacksBlockingServer
import com.faire.catalogs.proto.InternalBulkDeletePrepacksRequest
import com.faire.catalogs.proto.InternalBulkDeletePrepacksResponse
import com.faire.common.TokenType.PREPACK
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.proto.data.ProductCollection
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

/**
 * Limitation: does not manage the `soldInPrepacks` field on the associated product option.
 */
@Singleton
internal class FakeCatalogsRPCServiceInternalBulkDeletePrepacksBlockingServer @Inject constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceInternalBulkDeletePrepacksBlockingServer {

    override fun InternalBulkDeletePrepacks(
        request: InternalBulkDeletePrepacksRequest,
    ): InternalBulkDeletePrepacksResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsRPCServiceClient::InternalBulkDeletePrepacks,
            request,
        )

        for (token in request.prepackTokens) {
            val token = token.toToken<PREPACK>()
            serviceEventFixture.updatePrepack(token) { event ->
                event.copy(state = ProductCollection.State.DELETED)
            }
        }

        return InternalBulkDeletePrepacksResponse()
    }
}
