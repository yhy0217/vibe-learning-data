package com.faire.catalogs.products.shop_integration.endpoint

import com.faire.catalogs.products.internal.endpoint.ShopIntegrationUpdateProductOptionPricesApiHelper
import com.faire.catalogs.proto.CatalogsRPCServiceInternalUpdateProductOptionPricesBlockingServer
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesRequest
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesResponse
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.authentication.ShopIntegrationAccess
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
@OpenForTesting
internal class ShopIntegrationInternalUpdateProductOptionPricesAction @Inject constructor(
    private val shopIntegrationUpdateProductOptionPricesApiHelper: ShopIntegrationUpdateProductOptionPricesApiHelper,
) : WebAction, CatalogsRPCServiceInternalUpdateProductOptionPricesBlockingServer {

    @BackendAccess // Required for shadow-writing
    @ShopIntegrationAccess
    @LogRequest
    override fun InternalUpdateProductOptionPrices(
        request: InternalUpdateProductOptionPricesRequest,
    ): InternalUpdateProductOptionPricesResponse {
        return shopIntegrationUpdateProductOptionPricesApiHelper.updateProductPrices(request)
    }
}
