package com.faire.brand_page

import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.orders.brand_orders.CoreBrandOrderSetting.ORDER_MINIMUM_OVERRIDE_WINDOW_DAYS
import com.faire.product_detail_page.producers.LayoutRetailerToRetailerProducer
import com.faire.product_detail_page.producers.RetailerProducer
import com.faire.proto.data.Retailer
import com.faire.settings.Settings
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val HOURS_PER_DAY = 24L

/**
 * The `Retailer?` the brand page graph runs on: the PDP conversion plus the retailer's windowed order-minimum
 * overrides from the replica.
 *
 * The window cases port the backend's `BrandMinimumsTest` (`order minimum override expires after a day` and `second
 * order minimum override extends the override`). The backend deletes an expired override with a task and Layout
 * filters on read, so the observable behaviour (an expired override no longer counts, a repeated one starts the window
 * again) is the same.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class LayoutBrandPageRetailerProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerProducer: RetailerProducer

    @Inject
    private lateinit var producer: LayoutBrandPageRetailerProducer

    @Inject
    private lateinit var pdpRetailerProducer: LayoutRetailerToRetailerProducer

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settings: Settings

    @Test
    fun `fills the retailer's override that is inside the window`() {
        val brandToken = testSetupHelper.createBrand().token
        val retailerUser = retailerUserTesterFactory.create()
        testSetupHelper.createOrderMinimumOverride(brandToken, retailerUser.token)

        val retailer = produceRetailer(retailerUser)

        assertThat(retailer!!.orderMinimumOverrides.map { it.brandToken }).containsExactly(brandToken.id)
    }

    @Test
    fun `fills every override the retailer holds`() {
        val firstBrandToken = testSetupHelper.createBrand().token
        val secondBrandToken = testSetupHelper.createBrand().token
        val retailerUser = retailerUserTesterFactory.create()
        testSetupHelper.createOrderMinimumOverride(firstBrandToken, retailerUser.token)
        testSetupHelper.createOrderMinimumOverride(secondBrandToken, retailerUser.token)

        val retailer = produceRetailer(retailerUser)

        assertThat(retailer!!.orderMinimumOverrides.map { it.brandToken })
            .containsExactlyInAnyOrder(firstBrandToken.id, secondBrandToken.id)
    }

    @Test
    fun `excludes an override that is outside the window`() {
        val brandToken = testSetupHelper.createBrand().token
        val retailerUser = retailerUserTesterFactory.create()
        testSetupHelper.createOrderMinimumOverride(brandToken, retailerUser.token)

        clock.advance(windowDays() + 1, TimeUnit.DAYS)

        assertThat(produceRetailer(retailerUser)!!.orderMinimumOverrides).isEmpty()
    }

    @Test
    fun `keeps an override that is still inside the window`() {
        val brandToken = testSetupHelper.createBrand().token
        val retailerUser = retailerUserTesterFactory.create()
        testSetupHelper.createOrderMinimumOverride(brandToken, retailerUser.token)

        clock.advance(windowDays() * HOURS_PER_DAY - 1, TimeUnit.HOURS)

        assertThat(produceRetailer(retailerUser)!!.orderMinimumOverrides.map { it.brandToken })
            .containsExactly(brandToken.id)
    }

    @Test
    fun `a repeated override starts the window again`() {
        val brandToken = testSetupHelper.createBrand().token
        val retailerUser = retailerUserTesterFactory.create()
        testSetupHelper.createOrderMinimumOverride(brandToken, retailerUser.token)

        clock.advance(windowDays() * HOURS_PER_DAY - 1, TimeUnit.HOURS)
        testSetupHelper.createOrderMinimumOverride(brandToken, retailerUser.token)
        clock.advance(windowDays() * HOURS_PER_DAY - 1, TimeUnit.HOURS)

        assertThat(produceRetailer(retailerUser)!!.orderMinimumOverrides.map { it.brandToken })
            .containsExactly(brandToken.id)
    }

    @Test
    fun `excludes another retailer's override`() {
        val brandToken = testSetupHelper.createBrand().token
        val retailerUser = retailerUserTesterFactory.create()
        val otherRetailerUser = retailerUserTesterFactory.create()
        testSetupHelper.createOrderMinimumOverride(brandToken, otherRetailerUser.token)

        assertThat(produceRetailer(retailerUser)!!.orderMinimumOverrides).isEmpty()
        assertThat(produceRetailer(otherRetailerUser)!!.orderMinimumOverrides.map { it.brandToken })
            .containsExactly(brandToken.id)
    }

    @Test
    fun `a retailer with no overrides has an empty list`() {
        val retailerUser = retailerUserTesterFactory.create()

        assertThat(produceRetailer(retailerUser)!!.orderMinimumOverrides).isEmpty()
    }

    @Test
    fun `leaves brandName unset because no reader uses it`() {
        val brandToken = testSetupHelper.createBrand().token
        val retailerUser = retailerUserTesterFactory.create()
        testSetupHelper.createOrderMinimumOverride(brandToken, retailerUser.token)

        val override = produceRetailer(retailerUser)!!.orderMinimumOverrides.single()

        assertThat(override.brandToken).isEqualTo(brandToken.id)
        assertThat(override.brandName).isNull()
    }

    @Test
    fun `is the PDP retailer plus the overrides, and nothing else`() {
        val brandToken = testSetupHelper.createBrand().token
        val retailerUser = retailerUserTesterFactory.create()
        testSetupHelper.createOrderMinimumOverride(brandToken, retailerUser.token)

        val brandPageRetailer = produceRetailer(retailerUser)!!
        val pdpRetailer = retailerUser.inSession {
            pdpRetailerProducer.produces(retailerProducer.produces(sessionDataFor(retailerUser)))
        }!!

        assertThat(pdpRetailer.orderMinimumOverrides).isEmpty()
        assertThat(brandPageRetailer.copy(orderMinimumOverrides = listOf())).isEqualTo(pdpRetailer)
    }

    @Test
    fun `produces no retailer for a session without a retailer token`() {
        assertThat(producer.produces(retailerProducer.produces(FakeLoggedOutSessionData))).isNull()
    }

    @Test
    fun `throws notFound when the session retailer has no row in the Layout replica`() {
        val retailerWithoutRow = Token.generate<RETAILER>()

        assertThatThrownBy {
            producer.produces(retailerProducer.produces(FakeRetailerSessionData(retailerToken = retailerWithoutRow)))
        }.isNotFound()
    }

    private fun produceRetailer(retailerUser: RetailerUserTester): Retailer? {
        return retailerUser.inSession {
            producer.produces(retailerProducer.produces(sessionDataFor(retailerUser)))
        }
    }

    private fun sessionDataFor(retailerUser: RetailerUserTester): SessionData {
        return FakeRetailerSessionData(retailerToken = retailerUser.token)
    }

    private fun windowDays(): Long = settings.get(ORDER_MINIMUM_OVERRIDE_WINDOW_DAYS).toLong()
}
