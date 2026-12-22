package com.faire.catalogs.products.fulfillment.endpoint

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.api.common.toValidatedRequiredToken
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentPreferencesService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesResponse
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
internal class UpdateProductFulfillmentPreferencesAction @Inject constructor(
    private val authorizationHelper: ProductApiAuthorizationHelper,
    private val sessionDataProvider: SessionDataProvider,
    private val fulfillmentPreferencesService: ProductOptionFulfillmentPreferencesService,
) : WebAction {

    @Post("/api/catalogs/brand/{brandToken}/fulfillment-preferences")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @LogRequest
    fun updateProductFulfillmentPreferences(
        @PathParam("brandToken") brandToken: Token<BRAND>,
        @RequestBody request: UpdateProductFulfillmentPreferencesRequest,
    ): UpdateProductFulfillmentPreferencesResponse {
        val sessionData = sessionDataProvider.getOrThrow()

        if (!sessionData.isUserOf(brandToken)) {
            throw notFound(entityToken = brandToken, message = "Product not found")
        }

        val optionTokens = request.updates.map { update ->
            update.productOptionToken.toValidatedRequiredToken<PRODUCT_OPTION>()
        }

        val duplicateOptionTokens = optionTokens
            .groupingBy { it }
            .eachCount()
            .filter { it.value > 1 }
            .keys
        if (duplicateOptionTokens.isNotEmpty()) {
            throw badRequest(
                "Duplicate product option token in request: ${duplicateOptionTokens.first()}",
            )
        }

        if (optionTokens.isNotEmpty()) {
            authorizationHelper.checkCallerAccessToOptions(
                brandToken = brandToken,
                optionTokens = optionTokens,
            )
        }

        fulfillmentPreferencesService.updateFulfillmentPreferences(
            brandToken = brandToken,
            updates = request.updates,
        )

        return UpdateProductFulfillmentPreferencesResponse()
    }
}
