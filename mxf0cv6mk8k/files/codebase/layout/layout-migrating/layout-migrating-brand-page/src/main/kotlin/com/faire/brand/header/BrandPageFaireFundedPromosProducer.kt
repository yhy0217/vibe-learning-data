package com.faire.brand.header

import com.faire.brand.BrandPageFaireFundedPromosFetcher
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import com.faire.retailers.signup_incentive_overlap.FaireDirectRetailerWithFoiChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.brand.promos.FaireFundedPromo as FaireFundedPromoData

@Singleton
class BrandPageFaireFundedPromosProducer @Inject internal constructor(
    private val faireDirectRetailerWithFoiChecker: FaireDirectRetailerWithFoiChecker,
    private val brandPageFaireFundedPromosFetcher: BrandPageFaireFundedPromosFetcher,
) : Producer {
    @Produces
    fun produce(
        brand: Brand,
        retailer: Retailer?,
    ): List<FaireFundedPromoData> {
        if (retailer == null) return listOf()

        val isFDRetailerWithFOI = faireDirectRetailerWithFoiChecker.isFaireDirectRetailerWithFOI(
            retailerToken = retailer.token!!.toToken(),
        )

        return brandPageFaireFundedPromosFetcher.getFaireFundedPromos(
            brand = brand,
            retailer = retailer,
            isFDRetailerWithFOI = isFDRetailerWithFOI,
        )
    }
}
