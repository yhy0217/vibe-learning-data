package com.faire.catalogs.products.fulfillment.endpoint

import com.faire.catalogs.products.fulfillment.service.FulfillmentPreferencesUpdateOwnershipValidator
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentPreferencesService
import com.faire.catalogs.proto.CatalogsRPCServiceUpdateProductOptionFulfillmentPreferencesBlockingServer
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesResponse
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class UpdateProductOptionFulfillmentPreferencesRpcAction @Inject internal constructor(
    private val fulfillmentPreferencesService: ProductOptionFulfillmentPreferencesService,
    private val ownershipValidator: FulfillmentPreferencesUpdateOwnershipValidator,
) : WebAction,
    CatalogsRPCServiceUpdateProductOptionFulfillmentPreferencesBlockingServer {

    @BackendAccess
    @LogRequest
    override fun UpdateProductOptionFulfillmentPreferences(
        request: UpdateProductFulfillmentPreferencesRequest,
    ): UpdateProductFulfillmentPreferencesResponse {
        if (request.updates.isEmpty()) return UpdateProductFulfillmentPreferencesResponse()

        val brandToken = ownershipValidator.requireOwningBrand(request.updates)

        fulfillmentPreferencesService.updateFulfillmentPreferences(
            brandToken = brandToken,
            updates = request.updates,
        )

        return UpdateProductFulfillmentPreferencesResponse()
    }
}
