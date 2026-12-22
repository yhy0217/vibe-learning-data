package com.faire.catalogs.products.service

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.api.common.toValidatedRequiredToken
import com.faire.catalogs.persistence.delisting.queries.AdminDelistedProductQueries
import com.faire.catalogs.proto.GetDelistedProductsCountRequest
import com.faire.common.TokenType.BRAND
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.Transactor
import com.faire.proto.product_delisting.DelistedProductsCountResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Provides API implementations for product delisting.
 */
@Singleton
internal class BrandProductsDelistedProductsHelper @Inject constructor(
    private val transactor: Transactor,
    private val sessionProvider: SessionDataProvider,
) {

    fun getDelistedProductsCount(request: GetDelistedProductsCountRequest): DelistedProductsCountResponse {
        val brandToken = request.brandToken.toValidatedRequiredToken<BRAND>()
        if (!sessionProvider.getOrThrow().isEmployeeOrUserOf(brandToken)) throw unauthorized()
        val count = transactor.callPrimaryReadOnly { session ->
            AdminDelistedProductQueries.findDelistedProductCountByBrandToken(session, brandToken)
        }
        return DelistedProductsCountResponse(
            brandToken = brandToken.id,
            delistedProductsCount = count,
        )
    }
}
