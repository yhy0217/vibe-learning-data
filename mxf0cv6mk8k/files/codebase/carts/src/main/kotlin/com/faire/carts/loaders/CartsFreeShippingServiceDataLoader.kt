package com.faire.carts.loaders

import com.faire.carts.CartSetting.ENABLE_CARTS_SHIP_TO_ADDRESS_RESOLVER_260828
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Retailer
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitsFetcherBrand
import com.faire.retailers.insider.fromBrand
import com.faire.settings.Settings
import com.faire.shipments.CartsShipToAddressResolver
import com.faire.shipments.FreeShippingService
import com.faire.shipments.cost_prediction.BrandShippingZoneFetcher
import com.faire.shipments.data.fromAddress
import com.faire.shipping.proto.ShippingCostEstimateAddress
import jakarta.inject.Inject

class CartsFreeShippingServiceDataLoader @Inject internal constructor(
    private val brandShippingZoneFetcher: BrandShippingZoneFetcher,
    private val insiderBenefitService: CoreInsiderBenefitService,
    private val transactor: Transactor,
    private val cartsShipToAddressResolver: CartsShipToAddressResolver,
    private val settings: Settings,
) : FreeShippingService.DataLoader {
    override fun getFreeShippingThresholdMinAmount(
        retailer: Retailer,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, FaireMoney?> {
        val shippingAddress = resolveShippingAddress(retailer)
        val brandShippingZones = brandShippingZoneFetcher.fetchBrandShippingZones(
            brandTokens = brandTokens,
            shippingAddress = ShippingCostEstimateAddress.fromAddress(shippingAddress),
        )
        return brandShippingZones.mapValues { (_, brandShippingZone) ->
            brandShippingZone.freeShippingInformation?.minOrderAmount
        }
    }

    override fun getBrandInsiderBenefits(
        retailer: Retailer,
        brands: Set<Brand>,
    ): Map<Token<BRAND>, InsiderBrandBenefits?> {
        return insiderBenefitService.getBenefitsByBrandExtended(
            retailer = retailer,
            brands = brands.map { InsiderBenefitsFetcherBrand.fromBrand(it) },
            considerEligibleAsActive = false,
        )
    }

    private fun resolveShippingAddress(retailer: Retailer): Address {
        val retailerToken = retailer.token?.toToken<RETAILER>()
        if (retailerToken != null && settings.get(retailerToken, ENABLE_CARTS_SHIP_TO_ADDRESS_RESOLVER_260828)) {
            val resolvedAddress = transactor.callReplicaReadOnly { session ->
                cartsShipToAddressResolver.getDefaultShipToAddress(session, retailerToken)
            }
            return resolvedAddress ?: Address(country = retailer.country)
        }

        return retailer.defaultShippingAddress
            ?: retailer.address
            ?: Address(country = retailer.country)
    }
}
