package com.faire.layout.badges

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService.YearlyStatsKey
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BADGES)
internal class LayoutCoreVolumeBasedDiscountServiceDataLoaderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var layoutCoreVolumeBasedDiscountServiceDataLoader: LayoutCoreVolumeBasedDiscountServiceDataLoader

    @Test
    fun `LayoutCoreVolumeBasedDiscountServiceDataLoader works correctly`() {
        val brandToken1 = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()
        val year = 2021
        testSetupHelper.createRetailerBrandVolumeBasedDiscountStatus(
            retailerToken = retailerToken,
            brandToken = brandToken1,
            year = year,
            tier = VolumeBasedDiscountTierEnum.GOLD,
        )

        val brandToken2 = Token.generate<BRAND>()
        testSetupHelper.createRetailerBrandVolumeBasedDiscountStatus(
            retailerToken = retailerToken,
            brandToken = brandToken2,
            year = year,
            tier = VolumeBasedDiscountTierEnum.BRONZE,
        )

        val discounts = layoutCoreVolumeBasedDiscountServiceDataLoader.findRetailerBrandVolumeBasedDiscountStatusForBrands(
            retailerToken,
            listOf(brandToken1, brandToken2),
            listOf(year),
        )

        assertThat(discounts.getValue(YearlyStatsKey(brandToken1, year))).isEqualTo(VolumeBasedDiscountTierEnum.GOLD)
        assertThat(discounts.getValue(YearlyStatsKey(brandToken2, year))).isEqualTo(VolumeBasedDiscountTierEnum.BRONZE)
    }

    @Test
    fun `findRetailerYearlyStatsForBrands works correctly`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val brandToken3 = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()
        val year2021 = 2021
        val year2022 = 2022

        // Create yearly stats for multiple brands and years
        testSetupHelper.createRetailerBrandYearlyStats(
            retailerToken = retailerToken,
            brandToken = brandToken1,
            year = year2021,
            retailerGrossItemsMinor = 5000L,
        )

        testSetupHelper.createRetailerBrandYearlyStats(
            retailerToken = retailerToken,
            brandToken = brandToken1,
            year = year2022,
            retailerGrossItemsMinor = 7500L,
        )

        testSetupHelper.createRetailerBrandYearlyStats(
            retailerToken = retailerToken,
            brandToken = brandToken2,
            year = year2021,
            retailerGrossItemsMinor = 3200L,
        )

        // Create stats for a different retailer that shouldn't be returned
        testSetupHelper.createRetailerBrandYearlyStats(
            retailerToken = Token.generate<RETAILER>(),
            brandToken = brandToken3,
            year = year2021,
            retailerGrossItemsMinor = 9999L,
        )

        val yearlyStats = layoutCoreVolumeBasedDiscountServiceDataLoader.findRetailerYearlyStatsForBrands(
            retailerToken,
            listOf(brandToken1, brandToken2, brandToken3),
            listOf(year2021, year2022),
        )

        // Verify correct stats are returned
        assertThat(yearlyStats).hasSize(3)
        assertThat(yearlyStats.getValue(YearlyStatsKey(brandToken1, year2021))).isEqualTo(5000L)
        assertThat(yearlyStats.getValue(YearlyStatsKey(brandToken1, year2022))).isEqualTo(7500L)
        assertThat(yearlyStats.getValue(YearlyStatsKey(brandToken2, year2021))).isEqualTo(3200L)

        // Verify stats for different retailer are not included
        assertThat(yearlyStats).doesNotContainKey(YearlyStatsKey(brandToken3, year2021))
    }
}
