package com.faire.layout_compiler.product_tiles.producers

import com.faire.address.AddressFixtures.CANADA_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.MembershipTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.users.RetailerUserTester
import com.faire.retailers.insider.MembershipEligibility
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class LayoutRetailerProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var layoutRetailerProducer: LayoutRetailerProducer

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var membershipTestUtils: MembershipTestUtils

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `sessionRetailerProducer produces a session retailer correctly`() {
        val firstOrderAt = clock.currentDateTime().minusDays(7)
        val retailerUser = retailerUserTesterFactory.create(
            bestPostalCode = USA_ADDRESS.postalCode,
            shippingAddress = CANADA_ADDRESS,
            firstOrderAt = firstOrderAt,
            lastOrderAt = clock.currentDateTime(),
            firstOrderFreeShippingEnabled = true,
        )

        val layoutRetailer = retailerUser.getRetailer()
        with(layoutRetailer) {
            assertThat(firstOrderAtMillis).isEqualTo(firstOrderAt.millis)
            assertThat(firstOrderFreeShippingEnabled).isTrue()
            assertThat(shippingCountryCode).isEqualTo(CANADA_ADDRESS.country)
        }

        retailerUser.inSession {
            val sessionRetailer = layoutRetailerProducer.produces()!!
            assertThat(sessionRetailer).isEqualTo(layoutRetailer)
        }
    }

    @Test
    fun `sessionRetailerProducer reflects isLatestMembershipActive for an insider retailer`() {
        val retailerUser = retailerUserTesterFactory.create()
        membershipTestUtils.enrollInInsider(retailerUser.token, MembershipEligibility.NAM_V3_1999)

        val layoutRetailer = retailerUser.getRetailer()
        assertThat(layoutRetailer.isLatestMembershipActive).isTrue()

        retailerUser.inSession {
            val sessionRetailer = layoutRetailerProducer.produces()!!
            assertThat(sessionRetailer).isEqualTo(layoutRetailer)
        }
    }
}
