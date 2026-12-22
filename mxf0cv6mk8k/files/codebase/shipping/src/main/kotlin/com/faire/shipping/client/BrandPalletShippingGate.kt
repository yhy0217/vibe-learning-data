package com.faire.shipping.client

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.filterToSet
import com.faire.core.http.executeCatching
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.PalletShippingRoute
import com.faire.shipping.proto.GetPalletShippingBrandEligibilityRpcRequest
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
class BrandPalletShippingGate @Inject internal constructor(
    private val shippingRPCServiceApisClient: ShippingRPCServiceApisClient,
) {
    enum class Ineligibility {
        BRAND_NOT_ENABLED,
        BRAND_ELIGIBILITY_UNAVAILABLE,
        ROUTE_NOT_SUPPORTED,
    }

    fun ineligibility(brandToken: Token<BRAND>, shipFrom: Country?, shipTo: Country?): Ineligibility? {
        if (!PalletShippingRoute.isSupported(shipFrom, shipTo)) return Ineligibility.ROUTE_NOT_SUPPORTED
        val eligibleBrandTokens = getEligibleBrandTokens(setOf(brandToken))
            .getOrElse { return Ineligibility.BRAND_ELIGIBILITY_UNAVAILABLE }
        return if (brandToken in eligibleBrandTokens) null else Ineligibility.BRAND_NOT_ENABLED
    }

    fun eligibleBrandTokens(brandTokens: Set<Token<BRAND>>): Set<Token<BRAND>> {
        return getEligibleBrandTokens(brandTokens).getOrDefault(setOf())
    }

    private fun getEligibleBrandTokens(brandTokens: Set<Token<BRAND>>): Result<Set<Token<BRAND>>> {
        if (brandTokens.isEmpty()) return Result.success(setOf())
        return shippingRPCServiceApisClient.GetPalletShippingBrandEligibility()
            .executeCatching(GetPalletShippingBrandEligibilityRpcRequest(brandTokens = brandTokens.map { it.id }))
            .map { response -> brandTokens.filterToSet { response.eligibleByBrandToken[it.id] == true } }
            .onFailure { throwable ->
                logger.warn(
                    throwable,
                    "Treating brands as not eligible for pallet shipping because the eligibility lookup failed",
                    mapOf("brandTokens" to brandTokens.joinToString { it.id }),
                )
            }
    }
}
