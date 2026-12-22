package com.faire.carts.producers

import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService.BrandVolumeDiscountInfo
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandVolumeDiscountsProducer @Inject internal constructor(
    private val volumeBasedDiscountService: CoreVolumeBasedDiscountService,
) : Producer {
    @Produces
    fun produces(
        cartRetailer: CartRetailer,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, BrandVolumeDiscountInfo?> {
        return volumeBasedDiscountService.getBrandVolumeDiscountInfos(
            retailerToken = cartRetailer.token,
            brandTokens = brandTokens,
        )
    }
}
