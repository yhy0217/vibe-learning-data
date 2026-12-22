package com.faire.brand_page

import com.faire.address.Country
import com.faire.brand.header.ShouldShowDdpWhitelistedInfoProducer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import com.faire.shipments.BrandShippingPreferenceEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class LayoutBrandPageShouldShowDdpWhitelistedInfoProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var producer: ShouldShowDdpWhitelistedInfoProducer

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `returns false when the brand is not DDP whitelisted even though duties apply`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)

        assertThat(produce(brandToken, retailerCountry = Country.GBR)).isFalse()
    }

    @Test
    fun `returns false when brand is whitelisted but the shipment has no duties`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)
        seedDdpWhitelisted(brandToken)

        assertThat(produce(brandToken, retailerCountry = Country.CAN)).isFalse()
    }

    @Test
    fun `returns true when brand is whitelisted and the shipment would otherwise have duties`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)
        seedDdpWhitelisted(brandToken)

        assertThat(produce(brandToken, retailerCountry = Country.GBR)).isTrue()
    }

    @Test
    fun `returns true when shipment has no duties but retailer country differs from brand's based-in country`() {
        val brandToken = seedBrand(shipsFrom = Country.USA, basedIn = Country.CAN)
        seedDdpWhitelisted(brandToken)

        assertThat(produce(brandToken, retailerCountry = Country.USA, basedIn = Country.CAN)).isTrue()
    }

    @Test
    fun `returns false when shipment has no duties and retailer country matches brand's based-in country`() {
        val brandToken = seedBrand(shipsFrom = Country.USA, basedIn = Country.USA)
        seedDdpWhitelisted(brandToken)

        assertThat(produce(brandToken, retailerCountry = Country.USA, basedIn = Country.USA)).isFalse()
    }

    @Test
    fun `returns true from the duties status alone when the brand is based in the retailer's country`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN, basedIn = Country.USA)
        seedDdpWhitelisted(brandToken)

        assertThat(produce(brandToken, retailerCountry = Country.USA, basedIn = Country.USA)).isTrue()
    }

    @Test
    fun `returns true for an EU to EU shipment through the based-in fallback`() {
        val brandToken = seedBrand(shipsFrom = Country.DEU, basedIn = Country.DEU)
        seedDdpWhitelisted(brandToken)

        assertThat(produce(brandToken, retailerCountry = Country.FRA, basedIn = Country.DEU)).isTrue()
    }

    @Test
    fun `returns false without a retailer when there are no duties`() {
        val brandToken = seedBrand(shipsFrom = Country.CAN)
        seedDdpWhitelisted(brandToken)

        assertThat(produce(brandToken, retailerCountry = null)).isFalse()
    }

    private fun seedBrand(shipsFrom: Country, basedIn: Country = shipsFrom): Token<BRAND> {
        return testSetupHelper.createBrand(
            name = "Candle City",
            basedInState = null,
            basedInCountry = basedIn,
            shipsFromState = null,
            shipsFromCountry = shipsFrom,
            initialProductCount = 0,
        ).token
    }

    private fun seedDdpWhitelisted(brandToken: Token<BRAND>) {
        eventBus.simulatePublish(
            BrandShippingPreferenceEvent(brandToken = brandToken, version = 0L, ddpWhitelisted = true),
        )
    }

    private fun produce(
        brandToken: Token<BRAND>,
        retailerCountry: Country?,
        basedIn: Country = Country.CAN,
    ): Boolean {
        val retailerUser = retailerUserTesterFactory.create(country = retailerCountry ?: Country.USA, state = null)
        retailerUser.localeKey = LocaleKey.ENGLISH
        val retailer = retailerCountry?.let { Retailer(token = retailerUser.token.id, country = it.name) }
        return retailerUser.inSession {
            producer.produce(
                brandToken = brandToken,
                brand = Brand(token = brandToken.id, name = "Candle City", basedIn = basedIn.name),
                retailer = retailer,
                applicableMembershipBenefits = null,
            )
        }
    }
}
