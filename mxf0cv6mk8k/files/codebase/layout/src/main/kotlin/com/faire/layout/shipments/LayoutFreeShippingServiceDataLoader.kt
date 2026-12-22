package com.faire.layout.shipments

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.invariant.Invariant
import com.faire.core.observability.invariant.InvariantSeverity
import com.faire.layout.sessions.CurrentSessionInfo
import com.faire.layout.sessions.RetailerSessionInfo
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Retailer
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitServiceRetailer
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitsFetcherBrand
import com.faire.retailers.insider.fromBrand
import com.faire.shipments.FreeShippingService
import com.faire.shipments.ShippingAddressResolver
import com.faire.shipments.cost_prediction.BrandShippingZoneFetcher
import com.faire.shipments.data.fromAddress
import com.faire.shipping.proto.ShippingCostEstimateAddress
import jakarta.inject.Inject

private val logger = Logger.getLogger(ProductArea.SHIPPING)

/**
 * Layout implementation of [FreeShippingService.DataLoader].
 */
internal class LayoutFreeShippingServiceDataLoader @Inject constructor(
    private val shippingAddressResolver: ShippingAddressResolver,
    private val brandShippingZoneFetcher: BrandShippingZoneFetcher,
    private val insiderBenefitService: CoreInsiderBenefitService,
    private val currentSessionInfoProvider: ActionScopedOptional<CurrentSessionInfo>,
    invariantFactory: Invariant.Factory,
) : FreeShippingService.DataLoader {
    private val invariant = invariantFactory.create(logger)

    override fun getFreeShippingThresholdMinAmount(
        retailer: Retailer,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, FaireMoney?> {
        val shippingAddress = shippingAddressResolver.resolveAddress(retailer)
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
        val sessionInfo = currentSessionInfoProvider.getIfInScope()
        if (sessionInfo == null) {
            // Unreachable with a Retailer present, so an absent scope means it did not reach this
            // thread -- dropping every Insider benefit silently, and fast enough to read as a win.
            invariant.recordInvariantViolationWithKey(
                key = "layout-free-shipping-insider-benefits-out-of-scope",
                message = "No CurrentSessionInfo in scope while resolving Insider brand benefits",
                severity = InvariantSeverity.WARN,
                logMetadata = mapOf(
                    "retailerToken" to (retailer.token ?: ""),
                    "brandCount" to brands.size,
                ),
            )
            return mapOf()
        }
        val retailerSessionInfo = sessionInfo as? RetailerSessionInfo ?: return mapOf()

        return insiderBenefitService.getBenefitsByBrandExtended(
            retailer = retailerSessionInfo.toInsiderBenefitServiceRetailer(),
            brands = brands.map { InsiderBenefitsFetcherBrand.fromBrand(it) },
            considerEligibleAsActive = false,
        )
    }

    private fun RetailerSessionInfo.toInsiderBenefitServiceRetailer(): InsiderBenefitServiceRetailer {
        return InsiderBenefitServiceRetailer(
            token = retailerToken,
            stateForInsider = stateForInsider,
            latestMembershipState = latestMembershipState,
            latestMembershipVersion = latestMembershipVersion,
            latestMembershipFreeShippingAll = latestMembershipFreeShippingAll,
            country = country.iso3166alpha3.name,
            shippingCountry = shippingCountry?.iso3166alpha3?.name,
        )
    }
}
