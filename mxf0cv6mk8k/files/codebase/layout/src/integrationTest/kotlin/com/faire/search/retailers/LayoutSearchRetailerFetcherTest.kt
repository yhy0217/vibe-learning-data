package com.faire.search.retailers

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.data.StateOrProvince
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH_INFRASTRUCTURE)
internal class LayoutSearchRetailerFetcherTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var layoutSearchRetailerFetcher: LayoutSearchRetailerFetcher

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: Clock

    @Test
    fun `given a non-existent retailer token returns null`() {
        assertThat(layoutSearchRetailerFetcher.getSearchRetailer("r_123".toToken())).isNull()
    }

    @Test
    fun `fetches retailer fields correctly`() {
        val lastOrderAt = clock.currentDateTime().minusDays(5)
        val retailer = testSetupHelper.createRetailer(
            identityConfirmed = false,
            isOnlineOnly = true,
            isSocialSeller = true,
            country = Country.CAN,
            state = LegacyStateOrProvince.ON,
            bestPostalCode = "M5V 2T6",
            lastOrderAt = lastOrderAt,
        )

        val result = layoutSearchRetailerFetcher.getSearchRetailer(retailer.token)
        assertThat(result).isNotNull()
        assertThat(result!!.token).isEqualTo(retailer.token)
        assertThat(result.stateForInsider).isEqualTo(LegacyStateOrProvince.ON.name)
        assertThat(result.latestMembershipVersion).isNull()
        assertThat(result.latestMembershipState).isNull()
        assertThat(result.latestMembershipFreeShippingAll).isFalse()
        assertThat(result.country).isEqualTo(Country.CAN)
        assertThat(result.bestAddress?.country).isEqualTo(Country.CAN)
        assertThat(result.bestAddress?.legacyStateOrProvince).isEqualTo(LegacyStateOrProvince.ON)
        assertThat(result.bestAddress?.stateOrProvince).isEqualTo(StateOrProvince.CAN_ON)
        assertThat(result.bestAddress?.postalCode).isEqualTo("M5V 2T6")
        assertThat(result.identityConfirmed).isFalse()
        assertThat(result.createdAt).isNotNull()
        assertThat(result.isOnlineOnly).isTrue()
        assertThat(result.isSocialSeller).isTrue()
        assertThat(result.lastOrderAt).isEqualTo(lastOrderAt)
        assertThat(result.currency).isEqualTo(CurrencyUnit.USD)
        assertThat(result.emailAddress).isNull()
        assertThat(result.blacklisted).isFalse()
    }
}
