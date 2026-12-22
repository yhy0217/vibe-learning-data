package com.faire.catalogs.products.endpoint

import com.faire.api.Docs
import com.faire.catalogs.products.endpoint.ListProductsActionApiHelper
import com.faire.catalogs.proto.CatalogsRPCServiceListProductsBlockingServer
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.catalogs.proto.ListProductsResponse
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.authentication.ShippingAccess
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class ListProductsAction @Inject constructor(
    private val listProductsActionApiHelper: ListProductsActionApiHelper,
) : WebAction, CatalogsRPCServiceListProductsBlockingServer {

    @Docs(
        """
        Returns products for the specified brand.

      Pagination is token-based. The token contains all the information necessary to calculate the next page, so
      other parameters are ignored when a pageToken is provided.
      """,
    )
    @ShippingAccess
    @BackendAccess
    @LogRequest
    override fun ListProducts(
        request: ListProductsRequest,
    ): ListProductsResponse {
        return listProductsActionApiHelper.listProducts(request)
    }
}
