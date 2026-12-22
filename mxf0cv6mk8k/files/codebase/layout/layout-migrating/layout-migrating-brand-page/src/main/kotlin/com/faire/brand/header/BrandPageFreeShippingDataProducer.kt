package com.faire.brand.header

import com.faire.brand.BrandPageFreeShippingData
import com.faire.brand.BrandPageFreeShippingDataFetcher
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireFundedPromo.PromoType.NEW_ARRIVALS_FREE_SHIPPING
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.brand.promos.FaireFundedPromo as FaireFundedPromoData

@Singleton
class BrandPageFreeShippingDataProducer @Inject internal constructor(
    private val brandPageFreeShippingDataFetcher: BrandPageFreeShippingDataFetcher,
) : Producer {
    @Produces
    fun produce(
        brand: Brand,
        retailer: Retailer?,
        faireFundedPromos: List<FaireFundedPromoData>,
    ): BrandPageFreeShippingData {
        return brandPageFreeShippingDataFetcher.getFreeShippingData(
            brand = brand,
            retailer = retailer,
            faireFundedPromosHaveNewArrivalFreeShipping = faireFundedPromos.any {
                it.promoType == NEW_ARRIVALS_FREE_SHIPPING
            },
        )
    }
}
