package com.faire.catalogs.taxonomy.endpoint

import com.faire.catalogs.products.service.ProductFaireCategoryPathService
import com.faire.catalogs.proto.CatalogsRPCServiceGetProductFaireCategoryPathsBlockingServer
import com.faire.catalogs.proto.GetProductFaireCategoryPathsRequest
import com.faire.catalogs.proto.GetProductFaireCategoryPathsResponse
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.authentication.ShopIntegrationAccess
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
@OpenForTesting
internal class GetProductFaireCategoryPathsAction @Inject constructor(
    private val productFaireCategoryPathService: ProductFaireCategoryPathService,
) : WebAction, CatalogsRPCServiceGetProductFaireCategoryPathsBlockingServer {

    @BackendAccess
    @ShopIntegrationAccess
    @LogRequest
    override fun GetProductFaireCategoryPaths(
        request: GetProductFaireCategoryPathsRequest,
    ): GetProductFaireCategoryPathsResponse {
        return productFaireCategoryPathService.getProductFaireCategoryPaths(request)
    }
}
