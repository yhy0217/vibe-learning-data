package com.faire.catalogs.products.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.catalogs.products.service.ProductVariationAttributeEditor
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisUpdateProductVariationAttributesBlockingServer
import com.faire.catalogs.proto.MigratingUpdateProductVariationAttributesRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.LogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UpdateProductVariationAttributesRequest
import com.faire.proto.data.UpdateProductVariationAttributesResponse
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
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class UpdateProductVariationAttributesAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val productVariationAttributeEditor: ProductVariationAttributeEditor,
    private val authorizationHelper: ProductApiAuthorizationHelper,
) : WebAction, CatalogsRPCServiceMigratingApisUpdateProductVariationAttributesBlockingServer {

    @Post("/api/catalogs/product/{product_token}/variation/attributes")
    @LogResponse
    @LogRequest
    @UserSession(allowedRoles = [UserRole.MAKER_EDITOR, UserRole.MAKER, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(priority = Priority.NORMAL)
    @TagProductArea(ProductArea.PRODUCTS)
    fun updateProductVariationAttributes(
        @PathParam("product_token") productToken: Token<PRODUCT>,
        @RequestBody request: UpdateProductVariationAttributesRequest,
    ): UpdateProductVariationAttributesResponse = UpdateProductVariationAttributes(
        request = MigratingUpdateProductVariationAttributesRequest(productToken = productToken.id, request = request),
    )

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER_EDITOR, UserRole.MAKER, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @EndpointPriority(Priority.NORMAL)
    @LogRequest
    override fun UpdateProductVariationAttributes(
        request: MigratingUpdateProductVariationAttributesRequest,
    ): UpdateProductVariationAttributesResponse {
        val productToken = requireNotNull(request.productToken?.toValidatedToken<PRODUCT>()) { "productToken" }
        val variationAttributes = requireNotNull(request.request?.variationAttributes) { "request.variationAttributes" }

        val sessionData = sessionDataProvider.getOrThrow()
        authorizationHelper.checkCallerAccessToProduct(productToken, sessionData)

        return UpdateProductVariationAttributesResponse(
            productVariationAttributeEditor.updateProductVariationAttributes(
                productToken,
                variationAttributes,
                expectedOptimisticLockVersion = null,
            ),
        )
    }
}
