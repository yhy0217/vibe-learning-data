package com.faire.catalogs.products.internal.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.products.internal.service.ShopIntegrationProductsService
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesRequest
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesResponse
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.abbreviate
import com.faire.common.toNormalizedToken
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.gson.GsonBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.INTERNAL_API_PRODUCTS)
private const val MAX_INF0_LOG_LENGTH = 64 * 1024

/**
 * Provides the implementation for updating prices from shop-integration. This enables sharing implementations between
 * `catalogs` and `backend.`
 */
@TagProductArea(ProductArea.INTERNAL_API_PRODUCTS)
@Singleton
internal class ShopIntegrationUpdateProductOptionPricesApiHelper @Inject constructor(
    private val shopIntegrationProductsService: ShopIntegrationProductsService,
    gsonBuilderProvider: Provider<GsonBuilder>,
) {
    private val gson by lazy { gsonBuilderProvider.get().setPrettyPrinting().create() }

    fun updateProductPrices(
        request: InternalUpdateProductOptionPricesRequest,
    ): InternalUpdateProductOptionPricesResponse {
        val productToken = requireRequestNotNull(request.productToken?.toValidatedToken<PRODUCT>()) {
            "productToken"
        }

        // Protobuf numbers are not formatted correctly in the request log, so we have to manually log it
        val loggedMessage = "Updating prices for $productToken with request: \n${gson.toJson(request.optionPrices)}"
            .abbreviate(MAX_INF0_LOG_LENGTH)
        logger.info(loggedMessage)

        val priceUpdatesByOptionToken = request.optionPrices.mapKeys { it.key.toNormalizedToken<PRODUCT_OPTION>() }

        val updatedProduct = shopIntegrationProductsService.updateProductPrices(
            productToken = productToken,
            priceUpdatesByOptionToken = priceUpdatesByOptionToken,
        )
        return InternalUpdateProductOptionPricesResponse(product = updatedProduct)
    }
}
