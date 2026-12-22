package com.faire.layout.session

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.sessions.CurrentSessionInfoProvider
import com.faire.layout.sessions.LayoutRetailerMinimumOverrideCache
import com.faire.layout.sessions.RetailerSessionInfo
import com.faire.layout.users.RetailerUserTester
import com.faire.orders.brand_orders.CoreBrandOrderSetting.ORDER_MINIMUM_OVERRIDE_WINDOW_DAYS
import com.faire.retailers.insider.MembershipEligibility
import com.faire.settings.Settings
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutRetailerMinimumOverrideCacheTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var currentSessionInfoProvider: CurrentSessionInfoProvider

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var retailerMinimumOverrideCache: LayoutRetailerMinimumOverrideCache

    @Inject
    private lateinit var settings: Settings

    @Test
    fun `override minimums are populated after an override event`() {
        val brand = testSetupHelper.createBrand()

        val retailerUser = retailerUserTesterFactory.create()
        val retailerToken = retailerUser.token

        retailerUser.inSession {
            assertThat(retailerMinimumOverrideCache.checkMinimumOverrideExists(retailerToken)).isFalse()
        }

        testSetupHelper.createOrderMinimumOverride(brand.token, retailerToken)

        retailerUser.inSession {
            assertThat(retailerMinimumOverrideCache.checkMinimumOverrideExists(retailerToken)).isTrue()
        }
    }

    @Test
    fun `retailer override minimum does not return expired overrides`() {
        val brand = testSetupHelper.createBrand()

        val retailerUser = retailerUserTesterFactory.create()
        val retailerToken = retailerUser.token

        // create order minimum override event
        testSetupHelper.createOrderMinimumOverride(brand.token, retailerToken)

        retailerUser.inSession {
            val currentSessionInfo = getRetailerSessionInfo()
            assertThat(currentSessionInfo?.retailerToken).isEqualTo(retailerToken)
            assertThat(retailerMinimumOverrideCache.checkMinimumOverrideExists(retailerToken)).isTrue()
        }

        // check that expiring the override and updating the retailer makes this false
        val timeToExpire = settings.get(ORDER_MINIMUM_OVERRIDE_WINDOW_DAYS).toLong() + 1L
        clock.advance(timeToExpire, TimeUnit.DAYS)

        // retailer event should invalidate cache
        testSetupHelper.updateRetailer(retailerUser.token) { event ->
            event.copy(
                membershipEligibility = MembershipEligibility.NAM_V3_1999.name,
            )
        }

        retailerUser.inSession {
            assertThat(retailerMinimumOverrideCache.checkMinimumOverrideExists(retailerToken)).isFalse()
        }
    }

    @Test
    fun `retailer override minimums cache works with retailer events`() {
        val brand = testSetupHelper.createBrand()

        val retailerUser = retailerUserTesterFactory.create()
        val retailerToken = retailerUser.token

        testSetupHelper.createOrderMinimumOverride(brand.token, retailerToken)

        retailerUser.inSession {
            val currentSessionInfo = getRetailerSessionInfo()
            assertThat(currentSessionInfo?.retailerToken).isEqualTo(retailerToken)
            assertThat(retailerMinimumOverrideCache.checkMinimumOverrideExists(retailerToken)).isTrue()
        }

        // retailer event should invalidate cache
        testSetupHelper.updateRetailer(retailerUser.token) { event ->
            event.copy(
                membershipEligibility = MembershipEligibility.NAM_V3_1999.name,
            )
        }

        retailerUser.inSession {
            assertThat(retailerMinimumOverrideCache.checkMinimumOverrideExists(retailerToken)).isTrue()
        }

        // check that expiring the override and updating the retailer makes this false
        val timeToExpire = settings.get(ORDER_MINIMUM_OVERRIDE_WINDOW_DAYS).toLong() + 1L
        clock.advance(timeToExpire, TimeUnit.DAYS)

        // retailer event should invalidate cache
        testSetupHelper.updateRetailer(retailerUser.token) { event ->
            event.copy(
                membershipEligibility = MembershipEligibility.NAM_V3_1999.name,
            )
        }

        retailerUser.inSession {
            assertThat(retailerMinimumOverrideCache.checkMinimumOverrideExists(retailerToken)).isFalse()
        }
    }

    private fun getRetailerSessionInfo(): RetailerSessionInfo? {
        return (currentSessionInfoProvider.get().orElse(null) as? RetailerSessionInfo)
    }
}
