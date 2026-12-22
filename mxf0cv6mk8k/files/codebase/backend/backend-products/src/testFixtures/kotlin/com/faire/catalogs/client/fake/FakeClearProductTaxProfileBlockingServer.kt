package com.faire.catalogs.client.fake

import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisClearProductTaxProfileBlockingServer
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisClient
import com.faire.catalogs.proto.ClearProductTaxProfileRequest
import com.faire.catalogs.proto.ClearProductTaxProfileResponse
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
internal class FakeClearProductTaxProfileBlockingServer @Inject internal constructor(
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceMigratingApisClearProductTaxProfileBlockingServer {

    override fun ClearProductTaxProfile(request: ClearProductTaxProfileRequest): ClearProductTaxProfileResponse {
        requestRecorder.recordRequestAndThrowIfSet(CatalogsRPCServiceMigratingApisClient::ClearProductTaxProfile, request)

        // For testing purposes, we just return a successful response
        // The actual tax profile clearing logic is not needed for bulk upload tests
        return ClearProductTaxProfileResponse()
    }
}
