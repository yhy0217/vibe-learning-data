package com.faire.catalogs.products.fulfillment.endpoint

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequestNotNullOrEmpty
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentStrategyService
import com.faire.catalogs.proto.CatalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServer
import com.faire.catalogs.proto.UpdateProductOptionFulfillmentStrategiesRequest
import com.faire.catalogs.proto.UpdateProductOptionFulfillmentStrategiesResponse
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.ShippingAccess
import com.faire.proto.data.UserRole
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
internal class UpdateProductOptionFulfillmentStrategiesAction @Inject internal constructor(
    private val fulfillmentStrategyService: ProductOptionFulfillmentStrategyService,
) : WebAction,
    CatalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServer {

    @Post("/api/catalogs/admin/product-option/update-fulfillment-strategies")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_MANAGE_PRODUCT_INVENTORY])
    @LogRequest
    fun updateProductOptionFulfillmentStrategies(
        @RequestBody request: UpdateProductOptionFulfillmentStrategiesRequest,
    ): UpdateProductOptionFulfillmentStrategiesResponse {
        return updateFulfillmentStrategies(request)
    }

    /**
     * gRPC endpoint for the shipping service (ShipBob integration) to update fulfillment strategies.
     */
    @ShippingAccess
    @LogRequest
    override fun UpdateProductOptionFulfillmentStrategies(
        request: UpdateProductOptionFulfillmentStrategiesRequest,
    ): UpdateProductOptionFulfillmentStrategiesResponse {
        return updateFulfillmentStrategies(request)
    }

    private fun updateFulfillmentStrategies(
        request: UpdateProductOptionFulfillmentStrategiesRequest,
    ): UpdateProductOptionFulfillmentStrategiesResponse {
        val duplicateOptionTokens = request.updates
            .map { it.productOptionToken }
            .groupingBy { it }
            .eachCount()
            .filter { it.value > 1 }
            .keys
        if (duplicateOptionTokens.isNotEmpty()) {
            throw badRequest("Duplicate product option token in request: ${duplicateOptionTokens.first()}")
        }

        requireRequestNotNullOrEmpty(request.updates) { "Must provide at least one update on request." }

        fulfillmentStrategyService.updateFulfillmentStrategies(request.updates)

        return UpdateProductOptionFulfillmentStrategiesResponse()
    }
}
