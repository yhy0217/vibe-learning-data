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
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.products.GetProductGeoRestrictionsResponse
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
@OpenForTesting
internal class GetProductGeoRestrictionsAction @Inject constructor(
    private val authorizationHelper: ProductApiAuthorizationHelper,
    private val sessionDataProvider: SessionDataProvider,
    private val productGeoRestrictionsService: ProductGeoRestrictionsService,
) : WebAction {

    @Docs(
        """
        Returns a list of GeoConstraint objects representing countries and/or states/provinces where the product
        is unavailable. An empty list means the product is available everywhere (subject to brand-level
        restrictions).
        """,
    )
    @Get("/api/catalogs/brand/{brand_token}/products/{product_token}/geo-restrictions")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @EndpointPriority(priority = Priority.LOW)
    fun getProductGeoRestrictions(
        @PathParam("brand_token") brandToken: Token<BRAND>,
        @PathParam("product_token") productToken: Token<PRODUCT>,
    ): GetProductGeoRestrictionsResponse {
        val sessionData = sessionDataProvider.getOrThrow()

        if (!sessionData.isUserOf(brandToken)) {
            throw notFound(entityToken = brandToken, message = "Product not found")
        }

        authorizationHelper.checkCallerAccessToProduct(productToken, sessionData)

        val geoRestrictions = productGeoRestrictionsService.getActiveGeoRestrictionsForProduct(
            productToken = productToken,
        )

        return GetProductGeoRestrictionsResponse(
            geoRestrictions = geoRestrictions,
        )
    }
}
