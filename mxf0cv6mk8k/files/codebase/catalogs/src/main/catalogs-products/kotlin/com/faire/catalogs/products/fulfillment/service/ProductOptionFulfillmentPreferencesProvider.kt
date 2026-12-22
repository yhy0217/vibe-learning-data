package com.faire.catalogs.products.fulfillment.service

import com.faire.catalogs.products.api.ProductOptionFulfillmentPreferencesAccessor
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.products.fulfillment.FulfillmentPreferences
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest.FulfillmentPreferencesUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Public entry point for fulfillment preference reads and writes from other catalogs modules; wraps the module-internal
 * [ProductOptionFulfillmentPreferencesService] and keys results by `Token<PRODUCT_OPTION>` instead of raw strings.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
class ProductOptionFulfillmentPreferencesProvider @Inject internal constructor(
    private val fulfillmentPreferencesService: ProductOptionFulfillmentPreferencesService,
    private val ownershipValidator: FulfillmentPreferencesUpdateOwnershipValidator,
) : ProductOptionFulfillmentPreferencesAccessor {
    override fun getFulfillmentPreferencesByOptionToken(
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, FulfillmentPreferences> {
        return fulfillmentPreferencesService.getFulfillmentPreferences(productOptionTokens)
            .mapKeys { (optionToken, _) -> optionToken.toToken<PRODUCT_OPTION>() }
    }

    override fun updateFulfillmentPreferences(
        brandToken: Token<BRAND>,
        updates: List<FulfillmentPreferencesUpdate>,
    ) {
        if (updates.isEmpty()) return
        ownershipValidator.requireOwningBrand(updates, expectedBrandToken = brandToken)
        fulfillmentPreferencesService.updateFulfillmentPreferences(brandToken, updates)
    }
}
