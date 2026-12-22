package com.faire.catalogs.client.fake

import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceGetAppliedRecommendationsForProductBlockingServer
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.proto.product_listing_quality.GetAppliedRecommendationsForProductRequest
import com.faire.proto.product_listing_quality.GetAppliedRecommendationsForProductResponse
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
internal class FakeCatalogsRPCServiceGetAppliedRecommendationsForProductBlockingServer @Inject constructor(
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceGetAppliedRecommendationsForProductBlockingServer {
    override fun GetAppliedRecommendationsForProduct(
        request: GetAppliedRecommendationsForProductRequest,
    ): GetAppliedRecommendationsForProductResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsRPCServiceClient::GetAppliedRecommendationsForProduct,
            request,
        )
        return GetAppliedRecommendationsForProductResponse(recommendations = listOf())
    }
}
