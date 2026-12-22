package com.faire.catalogs.products.endpoint

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.Docs
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.catalogs.products.certifications.service.ProductCertificationsUpdater
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.products.ReplaceProductCertificationsRequest
import com.faire.proto.products.ReplaceProductCertificationsResponse
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Put
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class ReplaceProductCertificationsAction @Inject constructor(
    private val productCertificationsUpdater: ProductCertificationsUpdater,
    private val authorizationHelper: ProductApiAuthorizationHelper,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {
    @Docs("Replaces a products certifications")
    @Put("/api/catalogs/v2/{brand_token}/products/{product_token}/certifications")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER_EDITOR, UserRole.ADMIN, UserRole.MAKER])
    @EndpointPriority(priority = Priority.NORMAL)
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @LogRequest
    fun replaceProductCertifications(
        @PathParam("brand_token") brandToken: String,
        @PathParam("product_token") productToken: String,
        @RequestBody request: ReplaceProductCertificationsRequest,
    ): ReplaceProductCertificationsResponse {
        val brandTokenTyped = brandToken.toToken<BRAND>()
        val productTokenTyped = productToken.toToken<PRODUCT>()
        val sessionData = sessionDataProvider.getOrThrow()

        if (!sessionData.isUserOf(brandTokenTyped)) {
            throw notFound(entityToken = brandTokenTyped, message = "Product not found")
        }

        authorizationHelper.checkCallerAccessToProduct(productTokenTyped, sessionData)

        productCertificationsUpdater.updateProductCertifications(
            brandToken = brandTokenTyped,
            productToken = productTokenTyped,
            productCertifications = request.certifications,
        )

        return ReplaceProductCertificationsResponse()
    }
}
