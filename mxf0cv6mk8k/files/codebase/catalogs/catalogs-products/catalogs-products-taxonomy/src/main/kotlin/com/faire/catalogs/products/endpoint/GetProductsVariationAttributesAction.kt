package com.faire.catalogs.products.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.catalogs.products.service.ProductVariationAttributeEditor
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisGetProductsVariationAttributesBlockingServer
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.GetProductsVariationAttributesRequest
import com.faire.proto.data.GetProductsVariationAttributesResponse
import com.faire.proto.data.GetProductsVariationAttributesResponse.ProductResult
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
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class GetProductsVariationAttributesAction @Inject internal constructor(
    private val productVariationAttributeEditor: ProductVariationAttributeEditor,
    private val sessionDataProvider: SessionDataProvider,
    private val authorizationHelper: ProductApiAuthorizationHelper,
) : WebAction, CatalogsRPCServiceMigratingApisGetProductsVariationAttributesBlockingServer {

    // TODO Should be @Get
    @Post("/api/catalogs/product/variation/attributes")
    @LogResponse
    @LogRequest
    @UserSession(allowedRoles = [UserRole.MAKER_EDITOR, UserRole.MAKER, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(priority = Priority.NORMAL)
    @TagProductArea(ProductArea.PRODUCTS)
    fun getProductsVariationAttributes(
        @RequestBody request: GetProductsVariationAttributesRequest,
    ): GetProductsVariationAttributesResponse = GetProductsVariationAttributes(request)

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER_EDITOR, UserRole.MAKER, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @EndpointPriority(Priority.NORMAL)
    @LogRequest
    override fun GetProductsVariationAttributes(
        request: GetProductsVariationAttributesRequest,
    ): GetProductsVariationAttributesResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        for (productToken in request.productTokens) {
            authorizationHelper.checkCallerAccessToProduct(productToken.toToken(), sessionData)
        }

        val results = productVariationAttributeEditor.getProductVariationAttributes(request.productTokens.map { it.toToken() })

        return GetProductsVariationAttributesResponse(
            results.map { (productToken, variationAttributes) ->
                ProductResult(
                    productToken = productToken.id,
                    variationAttributes = variationAttributes,
                )
            },
        )
    }
}
