package com.faire.catalogs.inventory.endpoint

import com.faire.api.requireRequest
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.actions.definitions.inventory.GetOptionInventoriesByTokensMigratingAction
import com.faire.catalogs.inventory.products.endpoint.GetOptionInventoriesByTokensApiHelper
import com.faire.catalogs.proto.inventory.CatalogsMigratingInventoryApiRPCServiceGetOptionInventoriesByTokensBlockingServer
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.INVENTORY
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.GetOptionInventoriesByTokenRequest
import com.faire.proto.data.GetOptionInventoriesByTokenResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.Deadline
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import java.util.concurrent.TimeUnit

@Singleton
@TagProductArea(INVENTORY)
@OpenForTesting
internal class GetOptionInventoriesByTokensAction @Inject constructor(
    private val getOptionInventoriesByTokensApiHelper: GetOptionInventoriesByTokensApiHelper,
) : WebAction,
    GetOptionInventoriesByTokensMigratingAction,
    CatalogsMigratingInventoryApiRPCServiceGetOptionInventoriesByTokensBlockingServer {
    @Post("/api/catalogs/product-inventory/options-by-token")
    @EndpointPriority(priority = Priority.CRITICAL)
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(
        allowedRoles = [UserRole.MAKER_EDITOR, UserRole.MAKER, UserRole.CUSTOMER_SUPPORT, UserRole.ADMIN],
    )
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @LogRequest
    override fun getOptionInventoriesByTokens(
        @RequestBody request: GetOptionInventoriesByTokenRequest,
    ): GetOptionInventoriesByTokenResponse {
        val productOptionTokens = request.productOptionTokens
            .mapToSet { it.toToken<PRODUCT_OPTION>() }

        requireRequest(productOptionTokens.isNotEmpty()) {
            "No product option tokens were provided"
        }

        return getOptionInventoriesByTokensApiHelper.getOptionInventoriesByTokens(productOptionTokens)
    }

    @BackendAccess
    @Deadline(1, TimeUnit.MINUTES)
    @EndpointPriority(priority = Priority.CRITICAL)
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @UserSession(
        allowedRoles = [UserRole.MAKER_EDITOR, UserRole.MAKER, UserRole.CUSTOMER_SUPPORT, UserRole.ADMIN],
    )
    @LogRequest
    override fun GetOptionInventoriesByTokens(
        request: GetOptionInventoriesByTokenRequest,
    ): GetOptionInventoriesByTokenResponse {
        return getOptionInventoriesByTokens(request)
    }
}
