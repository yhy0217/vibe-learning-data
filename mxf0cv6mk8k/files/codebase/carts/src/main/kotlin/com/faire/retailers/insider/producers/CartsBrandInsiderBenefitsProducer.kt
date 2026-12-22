package com.faire.retailers.insider.producers

import com.faire.carts.producers.qualifiers.HasEligibleInsiderMembership
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.enrichment.products.ProductEnrichmentBatchSizes.BRAND_INSIDER_BENEFITS_PRODUCER_BATCH_SIZE
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitServiceRetailer
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitsFetcherBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsBrandInsiderBenefitsProducer @Inject internal constructor(
    private val coreInsiderBenefitService: CoreInsiderBenefitService,
) : Producer {
    @Produces
    fun produces(
        @Batched(BRAND_INSIDER_BENEFITS_PRODUCER_BATCH_SIZE)
        insiderBenefitsFetcherBrandsByToken: Map<Token<BRAND>, InsiderBenefitsFetcherBrand>,
        insiderBenefitServiceRetailer: InsiderBenefitServiceRetailer?,
        @HasEligibleInsiderMembership hasEligibleInsiderMembership: Boolean,
    ): Map<Token<BRAND>, ApplicableMembershipBenefits> {
        if (!hasEligibleInsiderMembership ||
            insiderBenefitServiceRetailer == null ||
            insiderBenefitsFetcherBrandsByToken.isEmpty()
        ) {
            return mapOf()
        }
        return coreInsiderBenefitService.getBenefitsByBrands(
            retailer = insiderBenefitServiceRetailer,
            brands = insiderBenefitsFetcherBrandsByToken.values,
        )
    }
}
