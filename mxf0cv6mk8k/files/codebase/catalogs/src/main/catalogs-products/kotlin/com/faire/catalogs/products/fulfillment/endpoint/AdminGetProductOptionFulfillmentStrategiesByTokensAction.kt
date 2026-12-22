package com.faire.catalogs.products.fulfillment.endpoint

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequestNotNullOrEmpty
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentStrategyService
import com.faire.catalogs.proto.AdminGetProductOptionFulfillmentStrategiesRequest
import com.faire.catalogs.proto.AdminGetProductOptionFulfillmentStrategiesResponse
import com.faire.catalogs.proto.AdminGetProductOptionFulfillmentStrategiesResponse.ProductOptionFulfillmentStrategyLookupEntry
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.product.OwningBrandCache
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.validation.annotations.EnableInputValidation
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
internal class AdminGetProductOptionFulfillmentStrategiesByTokensAction @Inject internal constructor(
    private val fulfillmentStrategyService: ProductOptionFulfillmentStrategyService,
    private val owningBrandCache: OwningBrandCache,
) : WebAction {

    @Post("/api/catalogs/admin/product-option/get-fulfillment-strategies")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_BRANDS])
    @EnableInputValidation
    @LogRequest
    fun getProductOptionFulfillmentStrategies(
        @RequestBody request: AdminGetProductOptionFulfillmentStrategiesRequest,
    ): AdminGetProductOptionFulfillmentStrategiesResponse {
        requireRequestNotNullOrEmpty(request.productOptionTokens) { "Must provide at least one token to look up." }
        val optionTokens = request.productOptionTokens.map { it.toToken<PRODUCT_OPTION>() }
        val duplicateOptionTokens = optionTokens
            .groupingBy { it }
            .eachCount()
            .filter { it.value > 1 }
            .keys
        if (duplicateOptionTokens.isNotEmpty()) {
            throw badRequest("Duplicate product option token in request: ${duplicateOptionTokens.first().id}")
        }

        val brandTokenByOptionToken = owningBrandCache.getOwningBrandForOptions(optionTokens)
        val unknownOptionTokens = optionTokens.filter { it !in brandTokenByOptionToken }
        if (unknownOptionTokens.isNotEmpty()) {
            throw badRequest(
                "Unknown product option token: ${unknownOptionTokens.joinToString { it.id }}",
            )
        }

        val recordedStrategyByOptionToken =
            fulfillmentStrategyService.getRecordedFulfillmentStrategies(optionTokens)
        return AdminGetProductOptionFulfillmentStrategiesResponse(
            entries = optionTokens.map { optionToken ->
                val recordedStrategy = recordedStrategyByOptionToken[optionToken]
                ProductOptionFulfillmentStrategyLookupEntry(
                    productOptionToken = optionToken.id,
                    brandToken = brandTokenByOptionToken.getValue(optionToken).id,
                    hasFulfillmentStrategyRecord = recordedStrategy != null,
                    fulfillmentStrategy = recordedStrategy,
                )
            },
        )
    }
}
