package com.faire.catalogs.products.fulfillment.endpoint

import com.faire.api.ApiException.Companion.notFound
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentPreferencesService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.products.fulfillment.GetProductOptionFulfillmentPreferencesResponse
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
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class GetProductOptionFulfillmentPreferencesAction @Inject constructor(
    private val authorizationHelper: ProductApiAuthorizationHelper,
    private val fulfillmentPreferencesService: ProductOptionFulfillmentPreferencesService,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {

    @Get("/api/catalogs/brand/{brandToken}/product-option/{optionToken}/fulfillment-preferences")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    fun getProductOptionFulfillmentPreferences(
        @PathParam("brandToken") brandToken: Token<BRAND>,
        @PathParam("optionToken") optionToken: Token<PRODUCT_OPTION>,
    ): GetProductOptionFulfillmentPreferencesResponse {
        val sessionData = sessionDataProvider.getOrThrow()

        if (!sessionData.isUserOf(brandToken)) {
            throw notFound(entityToken = brandToken, message = "Product not found")
        }

        authorizationHelper.checkCallerAccessToOptions(
            brandToken = brandToken,
            optionTokens = listOf(optionToken),
        )

        return GetProductOptionFulfillmentPreferencesResponse(
            fulfillmentPreferences = fulfillmentPreferencesService.getFulfillmentPreferences(optionToken),
        )
    }
}
