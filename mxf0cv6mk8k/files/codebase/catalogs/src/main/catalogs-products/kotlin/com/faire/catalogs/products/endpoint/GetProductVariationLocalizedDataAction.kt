package com.faire.catalogs.products.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.products.service.LocalProductVariationMapLocalizeDataFetcher
import com.faire.catalogs.proto.CatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.authentication.CartsAccess
import com.faire.persistence.Transactor
import com.faire.retailers.internal_service.InternalGetProductVariationLocalizedDataRequest
import com.faire.retailers.internal_service.InternalGetProductVariationLocalizedDataResponse
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

/**
 * Get the localized data for a product variation map.
 * Localized data is not included in the replication events because it would make the event too large to fit into
 * kinesis. Therefore replicating services fetch the data via RPC when they receive an event.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
@Suppress("unused") // shouldn't misk wire this up?
internal class GetProductVariationLocalizedDataAction @Inject constructor(
    private val transactor: Transactor,
    private val productVariationMapLocalizeDataFetcher: LocalProductVariationMapLocalizeDataFetcher,
) : WebAction, CatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer {

    @BackendAccess
    @CartsAccess
    @LogRequest
    override fun GetProductVariationMapLocalizedData(
        request: InternalGetProductVariationLocalizedDataRequest,
    ): InternalGetProductVariationLocalizedDataResponse {
        val productToken = requireRequestNotNull(request.productToken?.toValidatedToken<PRODUCT>()) {
            "productToken"
        }
        val version = requireRequestNotNull(request.version) { "version" }
        return productVariationMapLocalizeDataFetcher.getProductVariationMapLocalizedData(productToken, version)
    }
}
