package com.faire.carts.loaders

import com.faire.carts.persistence.RetailerBrandVolumeBasedDiscountStatusQueries
import com.faire.carts.persistence.RetailerBrandYearlyStatsQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService.YearlyStatsKey
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.VOLUME_BASED_DISCOUNTS)
internal class CartsCoreVolumeBasedDiscountServiceDataLoader @Inject constructor(
    private val transactor: Transactor,
) : CoreVolumeBasedDiscountService.DataLoader {
    override fun findRetailerBrandVolumeBasedDiscountStatusForBrands(
        retailerToken: Token<RETAILER>,
        brandTokens: List<Token<BRAND>>,
        years: List<Int>,
    ): Map<CoreVolumeBasedDiscountService.YearlyStatsKey, VolumeBasedDiscountTierEnum> {
        return transactor.callReplicaReadOnly { session ->
            RetailerBrandVolumeBasedDiscountStatusQueries.findRetailerBrandVolumeBasedDiscountStatusForBrands(
                session,
                retailerToken,
                brandTokens,
                years,
            )
        }.associate {
            YearlyStatsKey(it.brandToken, it.year) to it.tier
        }
    }

    override fun findRetailerYearlyStatsForBrands(
        retailerToken: Token<RETAILER>,
        brandTokens: List<Token<BRAND>>,
        years: List<Int>,
    ): Map<YearlyStatsKey, Long> {
        return transactor.callReplicaReadOnly { session ->
            RetailerBrandYearlyStatsQueries.findRetailerYearlyStatsForBrands(
                session,
                retailerToken,
                brandTokens,
                years,
            ).associate {
                YearlyStatsKey(it.brandToken, it.year) to it.retailerGrossItemsMinor
            }
        }
    }

    override fun findBrandsWithStatusForRetailer(
        retailerToken: Token<RETAILER>,
        currentYear: Int,
        previousYear: Int,
        includeCurrentYearRelationshipsWithoutStatus: Boolean,
    ): Set<Token<BRAND>> {
        TODO("Not yet implemented")
    }

    override fun findTierUnlockedAt(
        retailerToken: Token<RETAILER>,
        brandTokens: List<Token<BRAND>>,
        years: List<Int>,
    ): Map<Token<BRAND>, DateTime?> {
        TODO("Not yet implemented")
    }
}
