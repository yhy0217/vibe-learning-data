package com.faire.catalogs.products.fulfillment.endpoint

import com.faire.api.requireRequestNotNullOrEmpty
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentPreferencesService
import com.faire.catalogs.proto.CatalogsRPCServiceGetProductOptionFulfillmentPreferencesBlockingServer
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.authentication.ShippingAccess
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesRequest
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesResponse
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class GetProductOptionFulfillmentPreferencesRpcAction @Inject internal constructor(
    private val fulfillmentPreferencesService: ProductOptionFulfillmentPreferencesService,
) : WebAction,
    CatalogsRPCServiceGetProductOptionFulfillmentPreferencesBlockingServer {

    /**
     * gRPC endpoint for the shipping service (ShipBob integration) to get fulfillment preferences in batch.
     */
    @BackendAccess
    @ShippingAccess
    @LogRequest
    override fun GetProductOptionFulfillmentPreferences(
        request: GetProductFulfillmentPreferencesRequest,
    ): GetProductFulfillmentPreferencesResponse {
        requireRequestNotNullOrEmpty(request.productOptionTokens) { "Must provide at least one token to look up." }
        val preferencesByOptionToken = fulfillmentPreferencesService.getFulfillmentPreferences(
            request.productOptionTokens.map { it.toToken() },
        )
        return GetProductFulfillmentPreferencesResponse(
            fulfillmentPreferencesByOptionToken = preferencesByOptionToken,
        )
    }
}
