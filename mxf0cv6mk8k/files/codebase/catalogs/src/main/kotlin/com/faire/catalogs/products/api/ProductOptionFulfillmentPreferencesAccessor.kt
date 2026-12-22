package com.faire.catalogs.products.api

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.proto.products.fulfillment.FulfillmentPreferences
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest.FulfillmentPreferencesUpdate

interface ProductOptionFulfillmentPreferencesAccessor {
    fun getFulfillmentPreferencesByOptionToken(
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, FulfillmentPreferences>

    fun updateFulfillmentPreferences(
        brandToken: Token<BRAND>,
        updates: List<FulfillmentPreferencesUpdate>,
    )
}
