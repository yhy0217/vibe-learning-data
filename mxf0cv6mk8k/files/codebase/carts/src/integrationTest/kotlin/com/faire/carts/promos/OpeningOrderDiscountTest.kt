package com.faire.carts.promos

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.RetailerQueries
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.retailers.offers.opening_order_discount.OpeningOrderDiscountChecker
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class OpeningOrderDiscountTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var openingOrderDiscountChecker: OpeningOrderDiscountChecker

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: Clock

    @Test
    @RunJobs
    fun `opening order discount is no longer generated once a brand order is placed`() {
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()
        val retailerUser = retailerUserTesterFactory.create()
        val now = clock.currentDateTime()

        // make sure last ordered at time is non-null, or else the promo is valid for all brands
        transactor.callPrimary { session ->
            val dbRetailer = RetailerQueries.findByToken(session, retailerUser.retailerToken)
            dbRetailer.lastOrderAt = now
            session.update(dbRetailer)
        }

        assertThat(
            openingOrderDiscountChecker.getOpeningOrderEligibleBrands(
                setOf<Token<BRAND>>(brand1.token, brand2.token),
                OpeningOrderDiscountChecker.OpeningOrderDiscountCheckerRetailer(retailerUser.retailerToken, now),
            ),
        ).isEqualTo(setOf(brand1.token, brand2.token))

        testSetupHelper.createBrandOrder(retailerUser.retailerToken, brand1.token)
        assertThat(
            openingOrderDiscountChecker.getOpeningOrderEligibleBrands(
                setOf<Token<BRAND>>(brand1.token, brand2.token),
                OpeningOrderDiscountChecker.OpeningOrderDiscountCheckerRetailer(retailerUser.retailerToken, now),
            ),
        ).isEqualTo(setOf(brand2.token))
    }
}
