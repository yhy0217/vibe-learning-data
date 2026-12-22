package com.faire.catalogs.client.fake

import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.products.productLeadTimeOrNull
import com.faire.catalogs.proto.lead_time.CatalogsMigratingLeadTimeApiRPCServiceClient
import com.faire.catalogs.proto.lead_time.CatalogsMigratingLeadTimeApiRPCServiceGetProductLeadTimesBlockingServer
import com.faire.catalogs.proto.lead_time.GetProductLeadTimesRequest
import com.faire.catalogs.proto.lead_time.GetProductLeadTimesResponse
import com.faire.common.TokenType.PRODUCT
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.proto.data.ProductLeadTimeConfig
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

private const val MAX_PRODUCT_TOKENS = 100

@Singleton
internal class FakeCatalogsLeadTimeRPCServiceGetProductLeadTimesBlockingServer @Inject constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogLeadTimeRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsMigratingLeadTimeApiRPCServiceGetProductLeadTimesBlockingServer {
    override fun GetProductLeadTimes(request: GetProductLeadTimesRequest): GetProductLeadTimesResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsMigratingLeadTimeApiRPCServiceClient::GetProductLeadTimes,
            request,
        )

        requireRequestNotNull(request.productTokens) { "productTokens" }
        requireRequest(request.productTokens.size <= MAX_PRODUCT_TOKENS) {
            "Cannot specify more than $MAX_PRODUCT_TOKENS productTokens"
        }

        val leadTimeConfigsByProductToken = request.productTokens.mapNotNull { productTokenString ->
            val leadTimeEvent = serviceEventFixture.productLeadTimeOrNull(productTokenString.toToken<PRODUCT>())
                ?: return@mapNotNull null
            if (leadTimeEvent.deleted) return@mapNotNull null
            productTokenString to ProductLeadTimeConfig(
                lowerBoundLeadTimeDays = leadTimeEvent.lowerBoundLeadTimeDays,
                upperBoundLeadTimeDays = leadTimeEvent.upperBoundLeadTimeDays,
            )
        }.toMap()

        return GetProductLeadTimesResponse(
            leadTimeConfigsByProductToken = leadTimeConfigsByProductToken,
        )
    }
}
