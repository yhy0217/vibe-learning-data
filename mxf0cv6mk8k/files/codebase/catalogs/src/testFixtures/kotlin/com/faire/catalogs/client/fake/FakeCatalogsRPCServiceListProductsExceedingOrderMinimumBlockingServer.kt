package com.faire.catalogs.client.fake

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceListProductsExceedingOrderMinimumBlockingServer
import com.faire.catalogs.proto.ListProductsExceedingOrderMinimumRequest
import com.faire.catalogs.proto.ListProductsExceedingOrderMinimumResponse
import com.faire.common.TokenType.BRAND
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toCurrencyUnit
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

private const val DEFAULT_MAX_RESULTS = 5

@Singleton
internal class FakeCatalogsRPCServiceListProductsExceedingOrderMinimumBlockingServer @Inject constructor(
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceListProductsExceedingOrderMinimumBlockingServer {
    override fun ListProductsExceedingOrderMinimum(
        request: ListProductsExceedingOrderMinimumRequest,
    ): ListProductsExceedingOrderMinimumResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsRPCServiceClient::ListProductsExceedingOrderMinimum,
            request,
        )
        requireRequestNotNull(request.brandToken?.toValidatedToken<BRAND>()) {
            "brandToken is required"
        }
        val firstOrderMinimum = requireRequestNotNull(request.firstOrderMinimum) {
            "firstOrderMinimum is required"
        }
        val amountCents = requireRequestNotNull(firstOrderMinimum.amountCents) {
            "firstOrderMinimum.amountCents is required"
        }
        requireRequest(amountCents >= 0L) {
            "firstOrderMinimum.amountCents must be non-negative"
        }
        val currencyCode = requireRequestNotNull(firstOrderMinimum.currency) {
            "firstOrderMinimum.currency is required"
        }
        requireRequestNotNull(currencyCode.toCurrencyUnit()) {
            "firstOrderMinimum.currency is invalid"
        }
        requireRequest(request.maxResults == null || request.maxResults!! >= 0) {
            "maxResults must be non-negative"
        }
        resolvedMaxResults(request.maxResults)
        return ListProductsExceedingOrderMinimumResponse(
            products = listOf(),
            totalMatchingCount = 0,
        )
    }

    companion object {
        fun resolvedMaxResults(maxResults: Int?): Int {
            return (maxResults ?: DEFAULT_MAX_RESULTS).coerceAtMost(DEFAULT_MAX_RESULTS)
        }
    }
}
