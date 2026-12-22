package com.faire.carts.v2.checkout_summary.producers

import com.faire.address.Country
import com.faire.carts.v2.checkout_summary.qualifiers.DdpWhitelistedByBrandToken
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandOrder.FreeDutiesReason
import com.faire.proto.data.Retailer
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import com.faire.retailers.BrandCountryInfo
import com.faire.retailers.free_duties.FreeDutiesReasonChecker
import com.faire.taxes.CoreTaxInformationGenerator
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.DUTIES)
@Singleton
class FreeDutiesReasonByBrandProducer @Inject internal constructor(
    private val freeDutiesReasonChecker: FreeDutiesReasonChecker,
) : Producer {
    @Produces
    fun produce(
        retailer: Retailer,
        brands: Map<Token<BRAND>, Brand>,
        destinationCountry: Country?,
        insiderBenefitsByBrand: Map<Token<BRAND>, InsiderBrandBenefits>,
        @DdpWhitelistedByBrandToken ddpWhitelistedByBrandToken: Map<Token<BRAND>, Boolean>,
    ): Map<Token<BRAND>, FreeDutiesReason?> {
        val retailerToken = retailer.token?.toToken<RETAILER>() ?: return mapOf()
        if (destinationCountry == null) return mapOf()

        return brands.mapValues { (brandToken, brand) ->
            val insiderBenefits = insiderBenefitsByBrand[brandToken]
            // Passing a null brandTaxFormInfo keeps this in memory: the tax form never feeds taxableCountry.
            val brandTaxInformation = CoreTaxInformationGenerator.getBrandTaxInformation(brand, brandTaxFormInfo = null)
            val originCountry = brandTaxInformation.taxableCountry

            freeDutiesReasonChecker.getFreeDutiesReasonByCountries(
                retailerToken = retailerToken,
                sourceCountry = originCountry,
                destinationCountry = destinationCountry,
                applicableMembershipBenefits = insiderBenefits?.applicableMembershipBenefits,
                brandCountryInfo = BrandCountryInfo(
                    token = brandToken,
                    shipsFromCountry = Country.from(brand.shipsFromCountry),
                    basedInCountry = Country.from(brand.basedIn),
                ),
                ddpWhitelisted = ddpWhitelistedByBrandToken[brandToken],
            )
        }
    }
}
