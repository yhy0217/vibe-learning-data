package com.faire.catalogs.taxes.endpoint

import com.faire.catalogs.actions.definitions.UpdateProductTaxProfileMigratingAction
import com.faire.catalogs.products.service.ProductTaxProfileManager
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisUpdateProductTaxProfileBlockingServer
import com.faire.catalogs.proto.UpdateProductTaxProfileRequest
import com.faire.catalogs.proto.UpdateProductTaxProfileResponse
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
internal class UpdateProductTaxProfileAction @Inject constructor(
    private val productTaxProfileManager: ProductTaxProfileManager,
) : WebAction,
    UpdateProductTaxProfileMigratingAction,
    CatalogsRPCServiceMigratingApisUpdateProductTaxProfileBlockingServer {
    @BackendAccess
    @LogRequest
    override fun UpdateProductTaxProfile(
        request: UpdateProductTaxProfileRequest,
    ): UpdateProductTaxProfileResponse {
        return updateProductTaxProfile(request)
    }

    @LogRequest
    override fun updateProductTaxProfile(
        request: UpdateProductTaxProfileRequest,
    ): UpdateProductTaxProfileResponse {
        val productToken = requireNotNull(request.productToken) { "Product token is required" }
        val taxConfiguration = requireNotNull(request.taxConfiguration) { "Tax configuration is required" }

        productTaxProfileManager.setProductTaxProfile(
            productToken = productToken.toToken(),
            taxConfiguration = taxConfiguration,
        )

        return UpdateProductTaxProfileResponse()
    }
}
