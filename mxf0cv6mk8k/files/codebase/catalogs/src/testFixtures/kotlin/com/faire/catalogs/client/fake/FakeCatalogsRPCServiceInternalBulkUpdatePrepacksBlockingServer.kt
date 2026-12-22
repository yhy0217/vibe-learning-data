package com.faire.catalogs.client.fake

import com.faire.catalogs.client.RequestProtosConversionExtensions.toProto
import com.faire.catalogs.products.updatePrepack
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceInternalBulkUpdatePrepacksBlockingServer
import com.faire.catalogs.proto.InternalBulkUpdatePrepacksRequest
import com.faire.catalogs.proto.InternalBulkUpdatePrepacksResponse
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
internal class FakeCatalogsRPCServiceInternalBulkUpdatePrepacksBlockingServer @Inject constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceInternalBulkUpdatePrepacksBlockingServer {

    override fun InternalBulkUpdatePrepacks(
        request: InternalBulkUpdatePrepacksRequest,
    ): InternalBulkUpdatePrepacksResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsRPCServiceClient::InternalBulkUpdatePrepacks,
            request,
        )

        val updatedPrepacks = mutableListOf<ProductCollection>()

        for (prepack in request.prepacks) {
            val token = prepack.token!!.toToken<PREPACK>()
            val updatedEvent = serviceEventFixture.updatePrepack(token) { event ->
                event.copy(
                    state = prepack.state ?: event.state,
                    description = prepack.description ?: event.description,
                    extraDataForCatalogSync = event.extraDataForCatalogSync?.copy(
                        name = prepack.name ?: event.extraDataForCatalogSync?.name,
                        bundle = prepack.collectionBundle ?: event.extraDataForCatalogSync?.bundle,
                        hasPreorders = prepack.hasPreorders ?: event.extraDataForCatalogSync?.hasPreorders ?: false,
                    ),
                )
            }
            updatedPrepacks.add(updatedEvent.toProto())
        }

        return InternalBulkUpdatePrepacksResponse(
            prepacks = updatedPrepacks,
        )
    }
}
