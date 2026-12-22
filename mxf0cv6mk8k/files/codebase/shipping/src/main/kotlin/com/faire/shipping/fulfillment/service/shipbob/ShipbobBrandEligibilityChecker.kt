package com.faire.shipping.fulfillment.service.shipbob

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.forbidden
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipments.backend_views.MigratingShippingBrandQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPBOB)

@Singleton
@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobBrandEligibilityChecker @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
) {
    fun requireActive(brandToken: Token<BRAND>) {
        if (findBrandActiveOrNull(brandToken) != true) {
            logger.warn(
                "ShipBob OAuth rejected because brand is not active",
                mapOf("brandToken" to brandToken.id),
            )
            throw forbidden("Brand is not active")
        }
    }

    fun requireExists(brandToken: Token<BRAND>) {
        if (findBrandActiveOrNull(brandToken) == null) {
            logger.warn(
                "ShipBob OAuth rejected because brand does not exist",
                mapOf("brandToken" to brandToken.id),
            )
            throw badRequest("Brand not found: '${brandToken.id}'")
        }
    }

    private fun findBrandActiveOrNull(brandToken: Token<BRAND>): Boolean? =
        transactor.callPrimaryReadOnly { session ->
            MigratingShippingBrandQueries.findByTokenOrNull(session, brandToken)?.active
        }
}
