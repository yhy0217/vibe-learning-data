package com.faire.shop_integration.syncpos.shopify.reorder

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.Brand
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.FreeShippingReason
import com.faire.proto.data.Retailer
import com.faire.proto.insider.InsiderBrandCoverageModelOverrides
import com.faire.proto.retailers.free_shipping.DetailedFreeShippingReason
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBenefitService.Companion.CoverageDifference

/**
 * Added to be able to use FakeCartsServiceClient in tests.
 */
internal object NoOpCoreInsiderBenefitService : CoreInsiderBenefitService {
    override fun getBenefitsByBrand(
        retailer: Retailer,
        brands: Collection<Brand>,
    ): Map<Token<BRAND>, ApplicableMembershipBenefits> {
        return mapOf()
    }

    override fun getBenefitsByBrands(
        retailer: CoreInsiderBenefitService.InsiderBenefitServiceRetailer,
        brands: Collection<CoreInsiderBenefitService.InsiderBenefitsFetcherBrand>,
        modelOverrides: InsiderBrandCoverageModelOverrides?,
    ): Map<Token<BRAND>, ApplicableMembershipBenefits> {
        return mapOf()
    }

    @Deprecated("Use getBenefitsByBrandExtended with InsiderBenefitServiceRetailer instead")
    override fun getBenefitsByBrandExtended(
        retailer: Retailer,
        brands: Collection<CoreInsiderBenefitService.InsiderBenefitsFetcherBrand>,
        considerEligibleAsActive: Boolean,
        modelOverrides: InsiderBrandCoverageModelOverrides?,
    ): Map<Token<BRAND>, InsiderBrandBenefits> {
        return mapOf()
    }

    override fun getBenefitsByBrandExtended(
        retailer: CoreInsiderBenefitService.InsiderBenefitServiceRetailer,
        brands: Collection<CoreInsiderBenefitService.InsiderBenefitsFetcherBrand>,
        considerEligibleAsActive: Boolean,
        modelOverrides: InsiderBrandCoverageModelOverrides?,
    ): Map<Token<BRAND>, InsiderBrandBenefits> {
        return mapOf()
    }

    override fun getExtendedDetailedFreeShippingReasons(
        retailer: CoreInsiderBenefitService.InsiderBenefitServiceRetailer,
        brandTokens: Set<Token<BRAND>>,
        considerEligibleAsActive: Boolean,
        modelOverrides: InsiderBrandCoverageModelOverrides?,
    ): Map<Token<BRAND>, DetailedFreeShippingReason>? {
        return null
    }

    override fun areBrandsEligibleForFreeShipping(
        retailer: CoreInsiderBenefitService.InsiderBenefitServiceRetailer?,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, Boolean> {
        return mapOf()
    }

    override fun getFreeShippingReasonsForBrands(
        retailer: CoreInsiderBenefitService.InsiderBenefitServiceRetailer,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, FreeShippingReason> {
        return mapOf()
    }

    override fun getBrandOrderFreeShippingReasonsForBrands(
        retailer: CoreInsiderBenefitService.InsiderBenefitServiceRetailer,
        brandTokens: Set<Token<BRAND>>,
        includeInsiderEligible: Boolean,
    ): Map<Token<BRAND>, FreeShippingInformation.FreeShippingReason> {
        return mapOf()
    }

    override fun getBrandsEligibleForInsiderFreeShippingReason(
        brandTokens: Set<Token<BRAND>>,
        retailer: CoreInsiderBenefitService.InsiderBenefitServiceRetailer,
        modelOverrides: InsiderBrandCoverageModelOverrides?,
    ): Map<Token<BRAND>, FreeShippingInformation.FreeShippingReason> {
        return mapOf()
    }

    override fun getBrandCustomersFreeShippingReasons(
        brandToken: Token<BRAND>,
        retailerTokens: Set<Token<RETAILER>>,
    ): Map<Token<RETAILER>, FreeShippingInformation.FreeShippingReason> {
        return mapOf()
    }

    override fun areBrandsEligibleForFreeShippingReasons(
        retailer: CoreInsiderBenefitService.InsiderBenefitServiceRetailer?,
        brandTokens: Set<Token<BRAND>>,
        freeShippingReasons: Set<FreeShippingInformation.FreeShippingReason>,
    ): Map<Token<BRAND>, Boolean> {
        return mapOf()
    }

    override fun getDetailedFreeShippingReasons(
        retailer: CoreInsiderBenefitService.InsiderBenefitServiceRetailer,
        brandTokens: Set<Token<BRAND>>,
        modelOverrides: InsiderBrandCoverageModelOverrides?,
    ): Map<Token<BRAND>, DetailedFreeShippingReason> {
        return mapOf()
    }

    override fun areBrandsEligibleForFreeShippingByLocation(
        location: CoreInsiderBenefitService.InsiderBenefitLocationContext,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, Boolean> {
        return brandTokens.associateWith { false }
    }

    override fun getBrandsCoverageDifferenceForRetailer(
        retailer: CoreInsiderBenefitService.InsiderBenefitServiceRetailer,
        brandTokens: Set<Token<BRAND>>,
        modelOverrides: InsiderBrandCoverageModelOverrides?,
    ): CoverageDifference {
        TODO("Not yet implemented")
    }
}
