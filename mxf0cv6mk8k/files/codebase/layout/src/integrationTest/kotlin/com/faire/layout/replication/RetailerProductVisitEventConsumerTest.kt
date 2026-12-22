package com.faire.layout.replication

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbRetailerProductVisitTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class RetailerProductVisitEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `insert retailer product visit works correctly`() {
        val retailer = testSetupHelper.createRetailer()
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brand.token)
        val lastPerformedAtTime = clock.currentDateTime()

        testSetupHelper.createRetailerProductVisitData(
            retailerToken = retailer.token,
            productToken = product.token,
            lastPerformedAt = lastPerformedAtTime,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbRetailerProductVisit = session.createYawnCriteria(DbRetailerProductVisitTable) { rows ->
                addEq(rows.retailerToken, retailer.token)
            }.uniqueResult()!!
            with(dbRetailerProductVisit) {
                assertThat(retailerToken).isEqualTo(retailer.token)
                assertThat(productToken).isEqualTo(product.token)
                assertThat(lastPerformedAt).isEqualTo(lastPerformedAtTime)
                assertThat(version).isEqualTo(0L)
            }
        }

        val lastPerformedAtTime2 = lastPerformedAtTime.plusHours(1)
        val product2 = testSetupHelper.createProductForBrand(brand.token)
        testSetupHelper.createRetailerProductVisitData(
            retailerToken = retailer.token,
            productToken = product2.token,
            lastPerformedAt = lastPerformedAtTime2,
        )

        transactor.callPrimaryReadOnly { session ->
            val results = session.createYawnCriteria(DbRetailerProductVisitTable) { rows ->
                addEq(rows.retailerToken, retailer.token)
            }.list().sortedBy { result -> result.lastPerformedAt }
            assertThat(results).hasSize(2)
            with(results[0]) {
                assertThat(retailerToken).isEqualTo(retailer.token)
                assertThat(productToken).isEqualTo(product.token)
                assertThat(lastPerformedAt).isEqualTo(lastPerformedAtTime)
                assertThat(version).isEqualTo(0L)
            }
            with(results[1]) {
                assertThat(retailerToken).isEqualTo(retailer.token)
                assertThat(productToken).isEqualTo(product2.token)
                assertThat(lastPerformedAt).isEqualTo(lastPerformedAtTime2)
                assertThat(version).isEqualTo(0L)
            }
        }
    }
}
