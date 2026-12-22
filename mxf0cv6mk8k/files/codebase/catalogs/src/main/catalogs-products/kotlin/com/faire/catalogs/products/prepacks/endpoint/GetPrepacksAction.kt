package com.faire.catalogs.products.prepacks.endpoint

import com.faire.api.Docs
import com.faire.catalogs.prepack.endpoint.GetPrepacksApiHelper
import com.faire.catalogs.proto.CatalogsRPCServiceGetPrepacksBlockingServer
import com.faire.catalogs.proto.GetPrepacksRequest
import com.faire.catalogs.proto.GetPrepacksResponse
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
@TagProductArea(ProductArea.PREPACKS)
@OpenForTesting
internal class GetPrepacksAction @Inject constructor(
    private val getPrepacksApiHelper: GetPrepacksApiHelper,
) : WebAction, CatalogsRPCServiceGetPrepacksBlockingServer {

    @Docs(
        """
        Returns the prepacks for the requested product.

        If no prepack token is provided, all prepacks for the product are returned.
      """,
    )
    @BackendAccess
    @ShippingAccess
    @LogRequest
    override fun GetPrepacks(
        request: GetPrepacksRequest,
    ): GetPrepacksResponse {
        return getPrepacksApiHelper.getPrepacks(request)
    }
}
