package com.faire.catalogs.products.geo_restrictions.endpoint

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.Docs
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.catalogs.persistence.geo_restrictions.service.ProductGeoRestrictionsService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.products.UpdateProductGeoRestrictionsRequest
import com.faire.proto.products.UpdateProductGeoRestrictionsResponse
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
@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
@OpenForTesting
internal class UpdateProductGeoRestrictionsAction @Inject constructor(
    private val authorizationHelper: ProductApiAuthorizationHelper,
    private val sessionDataProvider: SessionDataProvider,
    private val productGeoRestrictionsService: ProductGeoRestrictionsService,
) : WebAction {

    @Docs(
        """
        Atomically replaces all geo restrictions for a product with the provided list.
        """,
    )
    @Put("/api/catalogs/brand/{brand_token}/products/{product_token}/geo-restrictions")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @EndpointPriority(priority = Priority.LOW)
    @LogRequest
    fun updateProductGeoRestrictions(
        @PathParam("brand_token") brandToken: Token<BRAND>,
        @PathParam("product_token") productToken: Token<PRODUCT>,
        @RequestBody request: UpdateProductGeoRestrictionsRequest,
    ): UpdateProductGeoRestrictionsResponse {
        if (request.productToken != null && request.productToken != productToken.id) {
            throw notFound(entityToken = productToken, message = "Product not found")
        }

        val sessionData = sessionDataProvider.getOrThrow()

        if (!sessionData.isUserOf(brandToken)) {
            throw notFound(entityToken = brandToken, message = "Product not found")
        }

        authorizationHelper.checkCallerAccessToProduct(productToken, sessionData)

        val updatedGeoRestrictions = productGeoRestrictionsService.updateGeoRestrictions(
            productToken = productToken,
            brandToken = brandToken,
            geoRestrictions = request.geoRestrictions,
        )

        return UpdateProductGeoRestrictionsResponse(
            productToken = productToken.id,
            geoRestrictions = updatedGeoRestrictions,
        )
    }
}
