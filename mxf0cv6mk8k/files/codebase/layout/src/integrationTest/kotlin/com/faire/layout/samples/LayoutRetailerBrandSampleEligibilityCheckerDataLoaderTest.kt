package com.faire.layout.samples

import com.faire.common.Token
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SAMPLES)
internal class LayoutRetailerBrandSampleEligibilityCheckerDataLoaderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dataLoader: LayoutRetailerBrandSampleEligibilityCheckerDataLoader

    @Test
    fun `monthly inbound count only includes requests created in the current month`() {
        clock.setNow(DateTime(2026, 10, 23, 13, 0, 0, DateTimeZone.UTC))
        val retailer = testSetupHelper.createRetailer()
        val brand = testSetupHelper.createBrand()
        val thisMonthRequest = testSetupHelper.createSampleRequest(brandToken = brand.token, retailerToken = retailer.token)
        eventBus.simulatePublish(
            thisMonthRequest.copy(
                token = Token.generate(),
                createdAt = DateTime(2026, 9, 30, 23, 59, 59, DateTimeZone.UTC),
            ),
        )
        testSetupHelper.createSampleRequest(brandToken = brand.token, retailerToken = retailer.token)

        assertThat(dataLoader.countMonthlyInboundSampleRequests(retailer.token)).isEqualTo(2)
    }
}
