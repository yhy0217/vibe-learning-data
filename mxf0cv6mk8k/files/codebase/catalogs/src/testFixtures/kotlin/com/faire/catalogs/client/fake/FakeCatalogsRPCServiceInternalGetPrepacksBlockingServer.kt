package com.faire.catalogs.client.fake

import com.faire.api.requireRequestNotNull
import com.faire.catalogs.client.RequestProtosConversionExtensions.toProto
import com.faire.catalogs.products.getPrepacksByProduct
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceGetPrepacksBlockingServer
import com.faire.catalogs.proto.GetPrepacksRequest
import com.faire.catalogs.proto.GetPrepacksResponse
import com.faire.common.TokenType.PRODUCT
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.proto.data.ProductCollection
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
internal class FakeCatalogsRPCServiceInternalGetPrepacksBlockingServer @Inject constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceGetPrepacksBlockingServer {

    override fun GetPrepacks(request: GetPrepacksRequest): GetPrepacksResponse {
        requestRecorder.recordRequestAndThrowIfSet(CatalogsRPCServiceClient::GetPrepacks, request)

        requireRequestNotNull(request.productToken) { "productToken must be provided" }
        requireRequestNotNull(request.brandToken) { "brandToken must be provided" }

        val productToken = request.productToken!!.toToken<PRODUCT>()

        var prepackEvents = serviceEventFixture.getPrepacksByProduct(productToken)

        if (request.prepackToken != null) {
            prepackEvents = prepackEvents.filter { it.token.id == request.prepackToken }
        }

        val protoPrepacks = prepackEvents
            .filter { it.state != ProductCollection.State.DELETED }
            .map { it.toProto() }

        return GetPrepacksResponse(prepacks = protoPrepacks)
    }
}
