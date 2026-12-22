package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbRetailerBrandYearlyStatsTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.VOLUME_BASED_DISCOUNTS)
@MiskTest(startService = true)
internal class RetailerBrandYearlyStatsConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `syncing retailer brand yearly stats works correctly`() {
        val brandToken = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()
        val year = 2021
        val retailerInstrumentTotalMinor = 5000L
        val retailerGrossItemsMinor = 8000L
        val retailerItemsTotalAfterItemLevelDiscountMinor = 7200L

        val yearlyStatsEvent = testSetupHelper.createRetailerBrandYearlyStats(
            retailerToken = retailerToken,
            brandToken = brandToken,
            year = year,
            retailerInstrumentTotalMinor = retailerInstrumentTotalMinor,
            retailerGrossItemsMinor = retailerGrossItemsMinor,
            retailerItemsTotalAfterItemLevelDiscountMinor = retailerItemsTotalAfterItemLevelDiscountMinor,
        )

        transactor.callReplicaReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbRetailerBrandYearlyStatsTable) { dbEntity ->
                addEq(dbEntity.cid.retailerToken, retailerToken)
                addEq(dbEntity.cid.brandToken, brandToken)
                addEq(dbEntity.cid.year, year)
            }.uniqueResult()!!

            assertThat(dbEntity.retailerInstrumentTotalMinor).isEqualTo(yearlyStatsEvent.retailerInstrumentTotalMinor)
            assertThat(dbEntity.retailerGrossItemsMinor).isEqualTo(yearlyStatsEvent.retailerGrossItemsMinor)
            assertThat(dbEntity.retailerItemsTotalAfterItemLevelDiscountMinor)
                .isEqualTo(yearlyStatsEvent.retailerItemsTotalAfterItemLevelDiscountMinor)
            assertThat(dbEntity.sourceVersion).isEqualTo(yearlyStatsEvent.version)
        }
    }

    @Test
    fun `updating existing retailer brand yearly stats works correctly`() {
        val brandToken = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()
        val year = 2022

        // Create initial stats
        testSetupHelper.createRetailerBrandYearlyStats(
            retailerToken = retailerToken,
            brandToken = brandToken,
            year = year,
            retailerInstrumentTotalMinor = 1000L,
            retailerGrossItemsMinor = 1500L,
            retailerItemsTotalAfterItemLevelDiscountMinor = 1300L,
        )

        testSetupHelper.createRetailerBrandYearlyStats(
            retailerToken = retailerToken,
            brandToken = brandToken,
            year = year,
            retailerInstrumentTotalMinor = 3000L,
            retailerGrossItemsMinor = 4500L,
            retailerItemsTotalAfterItemLevelDiscountMinor = 4000L,
            version = 1L,
        )

        transactor.callReplicaReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbRetailerBrandYearlyStatsTable) { dbEntity ->
                addEq(dbEntity.cid.retailerToken, retailerToken)
                addEq(dbEntity.cid.brandToken, brandToken)
                addEq(dbEntity.cid.year, year)
            }.uniqueResult()!!

            // Verify the values were updated
            assertThat(dbEntity.retailerInstrumentTotalMinor).isEqualTo(3000L)
            assertThat(dbEntity.retailerGrossItemsMinor).isEqualTo(4500L)
            assertThat(dbEntity.retailerItemsTotalAfterItemLevelDiscountMinor)
                .isEqualTo(4000L)
            assertThat(dbEntity.sourceVersion).isEqualTo(1L)
        }
    }
}
