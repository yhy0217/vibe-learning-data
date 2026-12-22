package com.faire.catalogs.taxes.endpoint

import com.faire.catalogs.actions.definitions.ClearProductTaxProfileMigratingAction
import com.faire.catalogs.products.service.ProductTaxProfileManager
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisClearProductTaxProfileBlockingServer
import com.faire.catalogs.proto.ClearProductTaxProfileRequest
import com.faire.catalogs.proto.ClearProductTaxProfileResponse
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.TAXES)
@OpenForTesting
internal class ClearProductTaxProfileAction @Inject constructor(
    private val productTaxProfileManager: ProductTaxProfileManager,
) : WebAction,
    ClearProductTaxProfileMigratingAction,
    CatalogsRPCServiceMigratingApisClearProductTaxProfileBlockingServer {
    @BackendAccess
    @LogRequest
    override fun ClearProductTaxProfile(
        request: ClearProductTaxProfileRequest,
    ): ClearProductTaxProfileResponse {
        return clearProductTaxProfile(request)
    }

    @LogRequest
    override fun clearProductTaxProfile(
        request: ClearProductTaxProfileRequest,
    ): ClearProductTaxProfileResponse {
        val productToken = requireNotNull(request.productToken) { "Product token is required" }

        productTaxProfileManager.clearProductTaxProfile(productToken.toToken())

        return ClearProductTaxProfileResponse()
    }
}
