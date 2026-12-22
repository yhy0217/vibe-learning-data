package com.faire.catalogs.client.fake

import com.faire.catalogs.client.RequestProtosConversionExtensions.toProto
import com.faire.catalogs.prepack.ProductCollectionEvent.ItemForCatalogSync
import com.faire.catalogs.products.createPrepack
import com.faire.catalogs.products.updateProductOption
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceInternalBulkCreatePrepacksBlockingServer
import com.faire.catalogs.proto.InternalBulkCreatePrepacksRequest
import com.faire.catalogs.proto.InternalBulkCreatePrepacksResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.proto.data.ProductCollection
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
internal class FakeCatalogsRPCServiceInternalBulkCreatePrepacksBlockingServer @Inject constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceInternalBulkCreatePrepacksBlockingServer {

    override fun InternalBulkCreatePrepacks(
        request: InternalBulkCreatePrepacksRequest,
    ): InternalBulkCreatePrepacksResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsRPCServiceClient::InternalBulkCreatePrepacks,
            request,
        )

        val createdPrepacks = request.prepacks.map { proto ->
            val brandToken = proto.brandToken!!.toToken<BRAND>()
            val itemsForCatalogSync = proto.items.mapIndexed { index, item ->
                ItemForCatalogSync(
                    token = item.token?.toToken() ?: Token.generate(),
                    productOptionToken = item.productOptionToken!!.toToken(),
                    productToken = item.productToken!!.toToken(),
                    quantity = item.quantity ?: 1,
                    ordering = item.ordering
                        ?: (index + 1), // callers responsibility to either provide all or no indexes.
                )
            }

            val event = serviceEventFixture.createPrepack(
                brandToken = brandToken,
                name = proto.name,
                description = proto.description ?: "description",
                bundle = proto.collectionBundle,
                state = proto.state ?: ProductCollection.State.ARCHIVED,
                ordering = null,
                hasPreorders = proto.hasPreorders ?: false,
                items = itemsForCatalogSync,
                idempotenceToken = proto.idempotenceToken,
            )

            for (item in proto.items) {
                serviceEventFixture.updateProductOption(item.productOptionToken!!.toToken()) { event ->
                    event.copy(soldInPrePacks = true)
                }
            }

            event.toProto()
        }

        return InternalBulkCreatePrepacksResponse(prepacks = createdPrepacks)
    }
}
