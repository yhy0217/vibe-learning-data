package com.faire.catalogs.client.fake

import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceSearchEligibleProductsExternalBlockingServer
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.proto.data.PaginationData
import com.faire.proto.data.SearchEligibleProductsRequest
import com.faire.proto.data.SearchEligibleProductsResponse
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
class FakeCatalogsRPCServiceSearchEligibleProductsExternalBlockingServer @Inject internal constructor(
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceSearchEligibleProductsExternalBlockingServer {

    override fun SearchEligibleProductsExternal(
        request: SearchEligibleProductsRequest,
    ): SearchEligibleProductsResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsRPCServiceClient::SearchEligibleProductsExternal,
            request,
        )

        // Return empty response for now - tests can configure this as needed
        return SearchEligibleProductsResponse(
            paginationData = request.paginationData?.let { requestPagination ->
                // Convert RequestPaginationData to PaginationData
                PaginationData(
                    pageNumber = requestPagination.pageNumber,
                    pageSize = requestPagination.pageSize,
                    pageCount = 0L,
                    totalResults = 0L,
                )
            },
            results = listOf(),
            productOptionAvailableInventory = mapOf(),
        )
    }
}
