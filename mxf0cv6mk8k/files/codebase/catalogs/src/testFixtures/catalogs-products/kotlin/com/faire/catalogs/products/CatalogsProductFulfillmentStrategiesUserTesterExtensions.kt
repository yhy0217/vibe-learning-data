package com.faire.catalogs.products

import com.faire.catalogs.products.fulfillment.endpoint.GetProductFulfillmentPreferencesAction
import com.faire.catalogs.products.fulfillment.endpoint.GetProductOptionFulfillmentPreferencesAction
import com.faire.catalogs.products.fulfillment.endpoint.GetProductOptionFulfillmentStrategiesAction
import com.faire.catalogs.products.fulfillment.endpoint.UpdateProductFulfillmentPreferencesAction
import com.faire.catalogs.products.fulfillment.endpoint.UpdateProductOptionFulfillmentPreferencesAction
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesRequest
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesResponse
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesRequest
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesResponse
import com.faire.proto.products.fulfillment.GetProductOptionFulfillmentPreferencesResponse
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesResponse
import com.faire.proto.products.fulfillment.UpdateProductOptionFulfillmentPreferencesRequest
import com.faire.proto.products.fulfillment.UpdateProductOptionFulfillmentPreferencesResponse

internal fun BrandUserTester.getProductOptionFulfillmentStrategies(
    request: GetProductOptionFulfillmentStrategiesRequest,
): GetProductOptionFulfillmentStrategiesResponse {
    return action<GetProductOptionFulfillmentStrategiesAction>().getProductOptionFulfillmentStrategies(request)
}

internal fun BrandUserTester.getProductFulfillmentPreferences(
    brandToken: Token<BRAND>,
    request: GetProductFulfillmentPreferencesRequest,
): GetProductFulfillmentPreferencesResponse {
    return action<GetProductFulfillmentPreferencesAction>().getProductFulfillmentPreferences(
        brandToken = brandToken,
        request = request,
    )
}

internal fun BrandUserTester.getProductOptionFulfillmentPreferences(
    brandToken: Token<BRAND>,
    optionToken: Token<PRODUCT_OPTION>,
): GetProductOptionFulfillmentPreferencesResponse {
    return action<GetProductOptionFulfillmentPreferencesAction>().getProductOptionFulfillmentPreferences(
        brandToken = brandToken,
        optionToken = optionToken,
    )
}

internal fun BrandUserTester.updateProductFulfillmentPreferences(
    brandToken: Token<BRAND>,
    request: UpdateProductFulfillmentPreferencesRequest,
): UpdateProductFulfillmentPreferencesResponse {
    return action<UpdateProductFulfillmentPreferencesAction>().updateProductFulfillmentPreferences(
        brandToken = brandToken,
        request = request,
    )
}

internal fun BrandUserTester.updateProductOptionFulfillmentPreferences(
    brandToken: Token<BRAND>,
    optionToken: Token<PRODUCT_OPTION>,
    request: UpdateProductOptionFulfillmentPreferencesRequest,
): UpdateProductOptionFulfillmentPreferencesResponse {
    return action<UpdateProductOptionFulfillmentPreferencesAction>().updateProductOptionFulfillmentPreferences(
        brandToken = brandToken,
        optionToken = optionToken,
        request = request,
    )
}
