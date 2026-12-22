package com.faire.catalogs.products.lead_time.endpoint

import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.lead_time.service.ProductLeadTimeUpdateService
import com.faire.catalogs.proto.lead_time.CatalogsMigratingLeadTimeApiRPCServiceUpdateProductLeadTimeBlockingServer
import com.faire.catalogs.proto.lead_time.UpdateProductLeadTimeRequest
import com.faire.catalogs.proto.lead_time.UpdateProductLeadTimeResponse
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.product.ProductOwnershipChecker
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
@OpenForTesting
internal class UpdateProductLeadTimeAction @Inject internal constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val productOwnershipChecker: ProductOwnershipChecker,
    private val productLeadTimeUpdateService: ProductLeadTimeUpdateService,
) : WebAction,
    CatalogsMigratingLeadTimeApiRPCServiceUpdateProductLeadTimeBlockingServer {

    @Post("/api/catalogs/product-lead-time/{product_token}/update")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @LogRequest
    @LogResponse
    fun updateProductLeadTime(
        @PathParam("product_token") productToken: String,
        @RequestBody request: UpdateProductLeadTimeRequest,
    ): UpdateProductLeadTimeResponse {
        val session = sessionDataProvider.getOrThrow()
        val productTokenTyped = productToken.toToken<PRODUCT>()
        productOwnershipChecker.checkProductOwner(session, productTokenTyped)
        productLeadTimeUpdateService.updateProductLeadTime(
            productToken = productTokenTyped,
            leadTimeConfig = request.leadTimeConfig,
        )
        return UpdateProductLeadTimeResponse()
    }

    @BackendAccess
    @LogRequest
    override fun UpdateProductLeadTime(request: UpdateProductLeadTimeRequest): UpdateProductLeadTimeResponse {
        val productToken = requireRequestNotNull(request.productToken) { "productToken" }.toToken<PRODUCT>()
        productLeadTimeUpdateService.updateProductLeadTime(
            productToken = productToken,
            leadTimeConfig = request.leadTimeConfig,
        )
        return UpdateProductLeadTimeResponse()
    }
}
