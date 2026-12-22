package com.faire.layout.badges

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailerBrandVolumeBasedDiscountStatusTable
import com.faire.layout.persistence.DbRetailerBrandYearlyStats
import com.faire.layout.persistence.DbRetailerBrandYearlyStatsTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService.YearlyStatsKey
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val BRAND_CHUNK_SIZE = 50

@Singleton
@TagProductArea(ProductArea.VOLUME_BASED_DISCOUNTS)
internal class LayoutCoreVolumeBasedDiscountServiceDataLoader @Inject constructor(
    private val transactor: Transactor,
) : CoreVolumeBasedDiscountService.DataLoader {
    override fun findRetailerBrandVolumeBasedDiscountStatusForBrands(
        retailerToken: Token<RETAILER>,
        brandTokens: List<Token<BRAND>>,
        years: List<Int>,
    ): Map<YearlyStatsKey, VolumeBasedDiscountTierEnum> {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbRetailerBrandVolumeBasedDiscountStatusTable) { dbEntity ->
                addEq(dbEntity.cid.retailerToken, retailerToken)
                addIn(dbEntity.cid.brandToken, brandTokens)
                addIn(dbEntity.cid.year, years)
            }.list()
        }.associate {
            YearlyStatsKey(it.cid.brandToken, it.cid.year) to it.tier
        }
    }

    override fun findRetailerYearlyStatsForBrands(
        retailerToken: Token<RETAILER>,
        brandTokens: List<Token<BRAND>>,
        years: List<Int>,
    ): Map<YearlyStatsKey, Long> {
        return brandTokens.chunked(BRAND_CHUNK_SIZE).flatMap { brandTokenChunk ->
            transactor.callReplicaReadOnly { session ->
                findRetailerYearlyStatsForBrands(
                    session,
                    retailerToken,
                    brandTokenChunk,
                    years,
                )
            }
        }.associate {
            YearlyStatsKey(it.cid.brandToken, it.cid.year) to it.retailerGrossItemsMinor
        }
    }

    override fun findBrandsWithStatusForRetailer(
        retailerToken: Token<RETAILER>,
        currentYear: Int,
        previousYear: Int,
        includeCurrentYearRelationshipsWithoutStatus: Boolean,
    ): Set<Token<BRAND>> {
        TODO("implement this for layout service, if needed")
    }

    override fun findTierUnlockedAt(
        retailerToken: Token<RETAILER>,
        brandTokens: List<Token<BRAND>>,
        years: List<Int>,
    ): Map<Token<BRAND>, DateTime?> {
        TODO("Not yet implemented")
    }

    private fun findRetailerYearlyStatsForBrands(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandTokens: List<Token<BRAND>>,
        years: List<Int>,
    ): List<DbRetailerBrandYearlyStats> {
        return session.createYawnCriteria(DbRetailerBrandYearlyStatsTable) { yearlyStats ->
            addEq(yearlyStats.cid.retailerToken, retailerToken)
            addIn(yearlyStats.cid.brandToken, brandTokens)
            addIn(yearlyStats.cid.year, years)
        }.list()
    }
}
