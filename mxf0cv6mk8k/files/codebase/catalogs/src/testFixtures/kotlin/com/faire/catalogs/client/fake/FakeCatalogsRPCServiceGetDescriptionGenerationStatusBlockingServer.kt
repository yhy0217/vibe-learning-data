package com.faire.catalogs.client.fake

import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceGetDescriptionGenerationStatusBlockingServer
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.proto.product_listing_quality.GetRecommendationGenerationStatusRequest
import com.faire.proto.product_listing_quality.GetRecommendationGenerationStatusResponse
import com.faire.proto.product_listing_quality.GetRecommendationGenerationStatusResponse.Status.UNSPECIFIED_NOT_GENERATING
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
internal class FakeCatalogsRPCServiceGetDescriptionGenerationStatusBlockingServer @Inject constructor(
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceGetDescriptionGenerationStatusBlockingServer {
    override fun GetDescriptionGenerationStatus(
        request: GetRecommendationGenerationStatusRequest,
    ): GetRecommendationGenerationStatusResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsRPCServiceClient::GetDescriptionGenerationStatus,
            request,
        )
        return GetRecommendationGenerationStatusResponse(status = UNSPECIFIED_NOT_GENERATING)
    }
}
