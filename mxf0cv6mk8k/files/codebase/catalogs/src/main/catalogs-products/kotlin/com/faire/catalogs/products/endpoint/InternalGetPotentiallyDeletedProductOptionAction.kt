package com.faire.catalogs.products.endpoint

import com.faire.api.Docs
import com.faire.catalogs.products.service.InternalGetPotentiallyDeletedProductOptionActionHelper
import com.faire.catalogs.proto.CatalogsRPCServiceInternalGetPotentiallyDeletedProductOptionBlockingServer
import com.faire.catalogs.proto.InternalGetPotentiallyDeletedProductOptionRequest
import com.faire.catalogs.proto.InternalGetPotentiallyDeletedProductOptionResponse
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.EXTERNAL_API_PRODUCTS)
@OpenForTesting
internal class InternalGetPotentiallyDeletedProductOptionAction @Inject constructor(
    private val internalGetPotentiallyDeletedProductOptionActionHelper:
    InternalGetPotentiallyDeletedProductOptionActionHelper,
) : WebAction, CatalogsRPCServiceInternalGetPotentiallyDeletedProductOptionBlockingServer {

    @Docs(
        """
       Return the requested product option, regardless of whether or not it was deleted.

       This is used in a very specific case for the external API when it needs
       to fetch an option that it recently deleted.
       We cannot use InternalGetProductsForBrand which also supports returning deleted data because it returns a
       different type.
       We cannot use ListProducts because it does not support fetching deleted options.
      """,
    )
    @BackendAccess
    @LogRequest
    override fun InternalGetPotentiallyDeletedProductOption(
        request: InternalGetPotentiallyDeletedProductOptionRequest,
    ): InternalGetPotentiallyDeletedProductOptionResponse {
        return internalGetPotentiallyDeletedProductOptionActionHelper
            .internalGetPotentiallyDeletedProductOption(request)
    }
}
