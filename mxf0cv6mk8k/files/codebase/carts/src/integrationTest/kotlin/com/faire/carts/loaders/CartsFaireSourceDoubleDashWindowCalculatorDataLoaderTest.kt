package com.faire.carts.loaders

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.fbf.faire_source.FaireSourceDoubleDashWindowCalculator
import com.faire.proto.data.BrandOrder.CreationReason.BACKORDER
import com.faire.proto.data.BrandOrder.CreationReason.SPLIT_ORDER
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class CartsFaireSourceDoubleDashWindowCalculatorDataLoaderTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var dataLoader: FaireSourceDoubleDashWindowCalculator.DataLoader

    @Test
    fun `active Insider comes from the replicated memberships`() {
        val insider = testSetupHelper.createRetailer()
        testSetupHelper.createMembership(retailerToken = insider.token)
        val nonInsider = testSetupHelper.createRetailer()

        assertThat(dataLoader.isActiveInsider(insider.token)).isTrue()
        assertThat(dataLoader.isActiveInsider(nonInsider.token)).isFalse()
    }

    @Test
    fun `time zone is the replicated retailer time zone`() {
        val retailer = testSetupHelper.createRetailer(timeZone = "America/Denver")
        val retailerWithoutTimeZone = testSetupHelper.createRetailer()

        assertThat(dataLoader.getRetailerTimeZone(retailer.token)).isEqualTo(DateTimeZone.forID("America/Denver"))
        assertThat(dataLoader.getRetailerTimeZone(retailerWithoutTimeZone.token)).isNull()
    }

    @Test
    fun `finds only uncanceled Faire Source orders placed in the range`() {
        val retailer = testSetupHelper.createRetailer()
        val start = clock.currentDateTime()
        val end = start.plusDays(1)

        testSetupHelper.createBrandOrder(retailer.token, Token.generate())
        testSetupHelper.createBrandOrder(retailer.token, Token.generate(), isFaireSource = true, createdAt = end)
        val canceled = testSetupHelper.createBrandOrder(retailer.token, Token.generate(), isFaireSource = true)
        testSetupHelper.cancelOrder(canceled.token)

        assertThat(dataLoader.hasFaireSourceOrder(retailer.token, start, end)).isFalse()

        testSetupHelper.createBrandOrder(retailer.token, Token.generate(), isFaireSource = true)

        assertThat(dataLoader.hasFaireSourceOrder(retailer.token, start, end)).isTrue()
    }

    @Test
    fun `ignores Faire Source brand orders not placed at checkout`() {
        val retailer = testSetupHelper.createRetailer()
        val start = clock.currentDateTime()
        val end = start.plusDays(1)

        testSetupHelper.createBrandOrder(
            retailer.token,
            Token.generate(),
            isFaireSource = true,
            creationReason = SPLIT_ORDER,
        )
        testSetupHelper.createBrandOrder(
            retailer.token,
            Token.generate(),
            isFaireSource = true,
            creationReason = BACKORDER,
        )

        assertThat(dataLoader.hasFaireSourceOrder(retailer.token, start, end)).isFalse()
    }
}
