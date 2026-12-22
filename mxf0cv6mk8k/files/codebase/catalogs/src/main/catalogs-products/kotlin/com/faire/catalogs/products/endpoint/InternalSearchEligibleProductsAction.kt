package com.faire.catalogs.products.endpoint

import com.faire.api.Docs
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.proto.CatalogsRPCServiceSearchEligibleProductsBlockingServer
import com.faire.catalogs.proto.InternalSearchEligibleProductsRequest
import com.faire.catalogs.proto.InternalSearchEligibleProductsResponse
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
@OpenForTesting
internal class InternalSearchEligibleProductsAction @Inject constructor(
    private val catalogsCRUDApiHelper: CatalogsCRUDApiHelper,
) : WebAction, CatalogsRPCServiceSearchEligibleProductsBlockingServer {

    @Docs(
        """
       Endpoint to allow brands to search their own products that are eligible to be added either to:
       * an existing brand order in the Edit Order feature
       * a new or existing brand invoice in the Invoice Tool feature
       * product collections of type STARTER on the Product Collections page

       Basically this is a search my products endpoint with some extra restrictions of what products can be bundled
       together in the same brand order, namely regarding preorders and shipping window restrictions.
      """,
    )
    @BackendAccess
    @DoNotLogRequest
    override fun SearchEligibleProducts(
        request: InternalSearchEligibleProductsRequest,
    ): InternalSearchEligibleProductsResponse = catalogsCRUDApiHelper.searchEligibleProducts(request)
}
