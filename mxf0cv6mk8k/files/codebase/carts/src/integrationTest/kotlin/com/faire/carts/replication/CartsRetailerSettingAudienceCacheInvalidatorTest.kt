package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.currency.CurrencyUnit
import com.faire.settings.audience.AudienceProfileLookup
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.joda.money.CurrencyUnit as JodaCurrencyUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsRetailerSettingAudienceCacheInvalidatorTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var audienceProfileLookup: AudienceProfileLookup

    @Test
    fun `audience profile lookup cache is correctly invalidated on retailer update`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val currency = audienceProfileLookup
            .getAudienceProfiles(setOf(retailerUserTester.retailerToken.id)).values.single().currency

        assertThat(currency).isEqualTo(CurrencyUnit.USD)

        testSetupHelper.updateRetailer(retailerUserTester.retailerToken) { event ->
            event.copy(currency = JodaCurrencyUnit.EUR.code)
        }

        val updatedCurrency = audienceProfileLookup
            .getAudienceProfiles(setOf(retailerUserTester.retailerToken.id)).values.single().currency

        assertThat(updatedCurrency).isEqualTo(CurrencyUnit.EUR)
    }
}
