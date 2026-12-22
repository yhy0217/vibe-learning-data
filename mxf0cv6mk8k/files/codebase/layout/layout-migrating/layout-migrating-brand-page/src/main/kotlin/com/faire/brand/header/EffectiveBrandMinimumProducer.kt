package com.faire.brand.header

import com.faire.brand.BrandMinimums
import com.faire.brand.fromBrand
import com.faire.brand.fromRetailer
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The brand's effective order minimum for the viewer. A brand listed in the [Retailer]'s `orderMinimumOverrides` has
 * a zero minimum, so the [Retailer] must carry the viewer's overrides for the minimum to be right.
 */
@Singleton
class EffectiveBrandMinimumProducer @Inject internal constructor(
    private val brandMinimums: BrandMinimums,
    private val userSessionCurrencyProvider: UserSessionCurrencyProvider,
) : Producer {
    @Produces
    fun produce(brand: Brand, retailer: Retailer?): FaireMoney {
        return brandMinimums.getEffectiveBrandMinimum(
            retailer = retailer?.let { BrandMinimums.BrandMinimumsRetailer.fromRetailer(it) },
            brand = BrandMinimums.BrandMinimumsBrand.fromBrand(brand),
            currencyUnit = userSessionCurrencyProvider.get(),
        )
    }
}
