package com.faire.catalogs.client

import com.faire.catalogs.client.fake.FakeCatalogsLeadTimeRPCServiceGetProductLeadTimesBlockingServer
import com.faire.catalogs.client.fake.FakeCatalogsLeadTimeRPCServiceUpdateProductLeadTimeBlockingServer
import com.faire.catalogs.proto.lead_time.CatalogsMigratingLeadTimeApiRPCServiceClient
import com.faire.catalogs.proto.lead_time.GetProductLeadTimesRequest
import com.faire.catalogs.proto.lead_time.GetProductLeadTimesResponse
import com.faire.catalogs.proto.lead_time.UpdateProductLeadTimeRequest
import com.faire.catalogs.proto.lead_time.UpdateProductLeadTimeResponse
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.grpc.GrpcSignature
import com.faire.common.grpc.TestGrpcCall
import com.squareup.wire.GrpcCall
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
class FakeCatalogsLeadTimeApiRPCServiceClient @Inject internal constructor(
    @Named("CatalogLeadTimeRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val updateProductLeadTimeBlockingServer:
    FakeCatalogsLeadTimeRPCServiceUpdateProductLeadTimeBlockingServer,
    private val getProductLeadTimesBlockingServer:
    FakeCatalogsLeadTimeRPCServiceGetProductLeadTimesBlockingServer,
) : CatalogsMigratingLeadTimeApiRPCServiceClient {
    fun <REQ, RES> takeRequests(func: GrpcSignature<REQ, RES>): List<REQ>
        where REQ : Message<REQ, *>,
              RES : Message<RES, *> {
        return requestRecorder.takeRequests(func)
    }

    fun clearRequests() {
        requestRecorder.clear()
    }

    fun reset() {
        requestRecorder.reset()
    }

    fun <REQ, RES> throwException(
        func: GrpcSignature<REQ, RES>,
        provider: () -> Throwable,
    ) where REQ : Message<REQ, *>,
            RES : Message<RES, *> {
        requestRecorder.throwException(func = func, provider = provider)
    }

    override fun UpdateProductLeadTime():
        GrpcCall<UpdateProductLeadTimeRequest, UpdateProductLeadTimeResponse> {
        return fakeGrpc(updateProductLeadTimeBlockingServer::UpdateProductLeadTime)
    }

    override fun GetProductLeadTimes(): GrpcCall<GetProductLeadTimesRequest, GetProductLeadTimesResponse> {
        return fakeGrpc(getProductLeadTimesBlockingServer::GetProductLeadTimes)
    }

    private fun <REQ : Message<REQ, *>, RES : Message<RES, *>> fakeGrpc(
        handler: (request: REQ) -> RES,
    ): GrpcCall<REQ, RES> = TestGrpcCall.makeGrpcCall(handler)
}
