package com.faire.layout.session

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.sessions.CurrentSessionCurrencyProvider
import com.faire.layout.users.RetailerUserTester
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LAYOUT_SERVICE)
@MiskTest(startService = true)
internal class CurrentSessionCurrencyProviderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var currentSessionCurrencyProvider: CurrentSessionCurrencyProvider

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `currentSessionCurrencyProvider returns the correct CurrencyUnit for the retailer`() {
        val canadianRetailer = retailerUserTesterFactory.create(
            country = Country.CAN,
            state = LegacyStateOrProvince.ON,
            currency = CAD,
        )
        canadianRetailer.inSession {
            val currency = currentSessionCurrencyProvider.get()
            assertThat(currency).isEqualTo(CAD)
        }

        val americanRetailer = retailerUserTesterFactory.create(
            country = Country.USA,
            state = LegacyStateOrProvince.NJ,
            currency = USD,
        )
        americanRetailer.inSession {
            val currency = currentSessionCurrencyProvider.get()
            assertThat(currency).isEqualTo(USD)
        }
    }
}
