package com.faire.catalogs.products.shop_integration.endpoint

import com.faire.api.Docs
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.products.internal.service.ShopIntegrationGetProductsForBrandHelper
import com.faire.catalogs.proto.CatalogsRPCServiceInternalGetProductsForBrandBlockingServer
import com.faire.catalogs.proto.InternalGetProductsForBrandRequest
import com.faire.catalogs.proto.InternalGetProductsForBrandResponse
import com.faire.catalogs.proto.toGetInternalProductsSortBy
import com.faire.common.toDateTime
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
@TagProductArea(ProductArea.FAIRESYNC)
@OpenForTesting
internal class ShopIntegrationInternalGetProductsForBrandAction @Inject constructor(
    private val shopIntegrationGetProductsForBrandHelper: ShopIntegrationGetProductsForBrandHelper,
) : WebAction, CatalogsRPCServiceInternalGetProductsForBrandBlockingServer {
    @Docs(
        """
      Returns products for a given brand.

      Pagination is cursor-based. The cursor is just a serialized copy of the query params for the next page. So, it is
      expected the first request contains filters and a limit and the next requests just use the cursor.
      """,
    )
    @BackendAccess // Required for shadow-reading
    @ShopIntegrationAccess
    @LogRequest
    override fun InternalGetProductsForBrand(
        request: InternalGetProductsForBrandRequest,
    ): InternalGetProductsForBrandResponse {
        val helperResponse = shopIntegrationGetProductsForBrandHelper.getProducts(
            brandToken = requireRequestNotNull(request.brandToken) { "brandToken" },
            limit = request.limit,
            cursor = request.cursor,
            sortBy = request.sortBy?.toGetInternalProductsSortBy(),
            updatedAtMin = request.updatedAtMin?.toDateTime()?.toString(),
            sku = request.sku,
            productTokens = request.productTokens.toSet(),
            includeDeleted = request.includeDeleted,
        )

        return InternalGetProductsForBrandResponse(
            products = helperResponse.products,
            nextPageCursor = helperResponse.nextPageCursor,
        )
    }
}
