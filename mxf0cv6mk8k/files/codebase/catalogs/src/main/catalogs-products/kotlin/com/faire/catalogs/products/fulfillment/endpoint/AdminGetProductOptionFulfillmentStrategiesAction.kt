package com.faire.catalogs.products.fulfillment.endpoint

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.api.requireRequestNotNullOrEmpty
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentStrategyService
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesRequest
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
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
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class AdminGetProductOptionFulfillmentStrategiesAction @Inject internal constructor(
    private val fulfillmentStrategyService: ProductOptionFulfillmentStrategyService,
    private val productOwnershipChecker: ProductOwnershipChecker,
) : WebAction {

    @Post("/api/catalogs/admin/brands/{brand_token}/product-option/get-fulfillment-strategies")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_BRANDS])
    @LogRequest
    fun getProductOptionFulfillmentStrategies(
        @PathParam("brand_token") brandToken: Token<BRAND>,
        @RequestBody request: GetProductOptionFulfillmentStrategiesRequest,
    ): GetProductOptionFulfillmentStrategiesResponse {
        requireRequestNotNullOrEmpty(request.productOptionTokens) { "Must provide at least one token to look up." }
        val optionTokens = request.productOptionTokens.map { it.toToken<PRODUCT_OPTION>() }

        if (!productOwnershipChecker.areProductOptionsOwnedByBrand(brandToken, optionTokens)) {
            throw unauthorized()
        }

        val entries =
            fulfillmentStrategyService.getFulfillmentStrategies(request.productOptionTokens.map { it.toToken() })
        return GetProductOptionFulfillmentStrategiesResponse(fulfillmentStrategies = entries)
    }
}
