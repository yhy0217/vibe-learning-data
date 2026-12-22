package com.faire.catalogs.products.lead_time.endpoint

import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.ProductBatchGetRequestValidator
import com.faire.catalogs.products.lead_time.service.ProductLeadTimeConfigLoader
import com.faire.catalogs.proto.lead_time.CatalogsMigratingLeadTimeApiRPCServiceGetProductLeadTimesBlockingServer
import com.faire.catalogs.proto.lead_time.GetProductLeadTimesRequest
import com.faire.catalogs.proto.lead_time.GetProductLeadTimesResponse
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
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
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
@OpenForTesting
internal class GetProductLeadTimesAction @Inject internal constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val productLeadTimeConfigLoader: ProductLeadTimeConfigLoader,
) : WebAction,
    CatalogsMigratingLeadTimeApiRPCServiceGetProductLeadTimesBlockingServer {

    @Post("/api/catalogs/product-lead-times/get")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @LogRequest
    @LogResponse
    fun getProductLeadTimes(@RequestBody request: GetProductLeadTimesRequest): GetProductLeadTimesResponse {
        ProductBatchGetRequestValidator.requireProductTokensWithinLimit(request.productTokens)

        val session = sessionDataProvider.getOrThrow()
        return GetProductLeadTimesResponse(
            leadTimeConfigsByProductToken = productLeadTimeConfigLoader.loadLeadTimeConfigs(
                productTokens = request.productTokens.map { it.toToken<PRODUCT>() },
                brandTokenForOwnershipFilter = session.brandToken,
            ),
        )
    }

    @BackendAccess
    @LogRequest
    override fun GetProductLeadTimes(request: GetProductLeadTimesRequest): GetProductLeadTimesResponse {
        requireRequestNotNull(request.productTokens) { "productTokens" }
        ProductBatchGetRequestValidator.requireProductTokensWithinLimit(request.productTokens)
        return GetProductLeadTimesResponse(
            leadTimeConfigsByProductToken = productLeadTimeConfigLoader.loadLeadTimeConfigs(
                productTokens = request.productTokens.map { it.toToken<PRODUCT>() },
                brandTokenForOwnershipFilter = null,
            ),
        )
    }
}
