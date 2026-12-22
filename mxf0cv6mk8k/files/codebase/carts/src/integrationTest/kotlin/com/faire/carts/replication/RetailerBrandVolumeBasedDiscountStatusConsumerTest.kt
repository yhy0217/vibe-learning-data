package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbRetailerBrandVolumeBasedDiscountStatusTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.VOLUME_BASED_DISCOUNTS)
@MiskTest(startService = true)
internal class RetailerBrandVolumeBasedDiscountStatusConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `syncing volume based discounts works correctly`() {
        val brandToken = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()
        val year = 2021
        val brandVolumeDiscountStatus = testSetupHelper.createRetailerBrandVolumeBasedDiscountStatus(
            retailerToken = retailerToken,
            brandToken = brandToken,
            year = year,
            tier = VolumeBasedDiscountTierEnum.GOLD,
        )
        transactor.callReplicaReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbRetailerBrandVolumeBasedDiscountStatusTable) { dbEntity ->
                addEq(dbEntity.retailerToken, retailerToken)
                addEq(dbEntity.brandToken, brandToken)
                addEq(dbEntity.year, year)
            }.uniqueResult()!!
            assertThat(dbEntity.tier).isEqualTo(brandVolumeDiscountStatus.tier)
        }
    }
}
