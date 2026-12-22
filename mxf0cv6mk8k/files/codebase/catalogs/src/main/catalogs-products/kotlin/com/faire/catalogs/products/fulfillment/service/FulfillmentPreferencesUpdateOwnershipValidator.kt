package com.faire.catalogs.products.fulfillment.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.api.common.toValidatedRequiredToken
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.OwningBrandCache
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest.FulfillmentPreferencesUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
internal class FulfillmentPreferencesUpdateOwnershipValidator @Inject constructor(
    private val owningBrandCache: OwningBrandCache,
) {
    fun requireOwningBrand(
        updates: List<FulfillmentPreferencesUpdate>,
        expectedBrandToken: Token<BRAND>? = null,
    ): Token<BRAND> {
        val optionTokens = updates.map { update ->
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

        val owningBrandByOptionToken = owningBrandCache.getOwningBrandForOptions(optionTokens)
        val brandToken = expectedBrandToken
            ?: owningBrandByOptionToken[optionTokens.first()]
            ?: throw notFound(entityToken = optionTokens.first(), message = "Options not found")

        val optionTokensNotOwnedByBrand = optionTokens.filter { owningBrandByOptionToken[it] != brandToken }
        if (optionTokensNotOwnedByBrand.isNotEmpty()) {
            throw notFound(entityTokens = optionTokensNotOwnedByBrand, message = "Options not found")
        }

        return brandToken
    }
}
