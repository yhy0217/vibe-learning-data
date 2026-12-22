package com.faire.catalogs.products.endpoint

import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.products.tariff_code.service.ProductTariffInformationUpdater
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.session.SessionDataProvider
import com.faire.proto.data.UpdateProductTariffInformationRequest
import com.faire.proto.data.UpdateProductTariffInformationResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Helper class for updating tariff information API endpoint.
 */
@Singleton
internal class UpdateTariffInformationApiHelper @Inject constructor(
    private val productTariffInformationUpdater: ProductTariffInformationUpdater,
    private val sessionDataProvider: SessionDataProvider,
) {
    fun updateTariffInformation(
        request: UpdateProductTariffInformationRequest,
    ): UpdateProductTariffInformationResponse {
        val tariffInformationByProductToken = request.tariffInformationByProductToken
        requireRequest(tariffInformationByProductToken.isNotEmpty()) { "Must provide non-empty tariff info to update" }

        val brandToken = requireRequestNotNull(request.brandToken) { "Missing brand token" }.toToken<BRAND>()
        sessionDataProvider.getOrThrow().checkEmployeeOrUserOf(brandToken)
        return UpdateProductTariffInformationResponse(
            products = productTariffInformationUpdater.update(brandToken, tariffInformationByProductToken),
        )
    }
}
