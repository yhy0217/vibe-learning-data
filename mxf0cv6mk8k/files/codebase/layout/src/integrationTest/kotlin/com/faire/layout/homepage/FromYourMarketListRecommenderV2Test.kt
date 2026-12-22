package com.faire.layout.homepage

import com.faire.brand.promos.BrandPromoEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames.FROM_YOUR_MARKET_LIST
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentByName
import com.faire.layout.users.RetailerUserTester
import com.faire.promotional_events.PromotionalEventSetting.ALL_PROMOTIONAL_EVENTS_CONFIGURATION
import com.faire.proto.common.PromotionalEventType.FAIRE_MARKET_JULY_2024
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ALL_PRODUCTS
import com.faire.proto.data.ConfigurableLayoutElementColors
import com.faire.proto.data.CurrentPromotionalEventResponse
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BRAND_COUNT_ON_MARKET_LIST = 6

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@MiskTest(startService = true)
internal class FromYourMarketListRecommenderV2Test {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        val now = testSetupHelper.serviceEventFixture.clock.currentDateTime()
        val activeEvent = testSetupHelper.createPromotionalEvent(
            overrideLegacyEventType = FAIRE_MARKET_JULY_2024,
            startAt = now.minusHours(1),
            endAt = now.plusDays(2),
            marketListLaunchTime = now.minusHours(1),
        )
        val activeEventWithStyle = activeEvent.copy(
            event = activeEvent.event?.copy(
                mainStyle = CurrentPromotionalEventResponse.PromotionalEvent.Style(
                    layoutElementColors = ConfigurableLayoutElementColors(
                        mainTextColor = "#FFFFFF",
                        descriptionTextColor = "#FFFFFF",
                        backgroundColor = "#111111",
                    ),
                    marketListlayoutElementColors = ConfigurableLayoutElementColors(
                        mainTextColor = "#111111",
                        descriptionTextColor = "#222222",
                        backgroundColor = "#F7F7F7",
                    ),
                ),
            ),
        )
        settingsMutator.writeSingleValue(
            setting = ALL_PROMOTIONAL_EVENTS_CONFIGURATION,
            value = listOf(activeEventWithStyle),
        )
    }

    @Test
    fun `market homepage renders from your market list component when enough brands are present`() {
        val brandTokens = (0 until BRAND_COUNT_ON_MARKET_LIST).map { createBrandAndPromo() }
        retailerUser.addBrandsToMarketList(brandTokens.toSet(), FAIRE_MARKET_JULY_2024)

        val viewLayout = retailerUser.getHomepageSDUIViewLayout()
        val marketListComponent = viewLayout.getComponentByName(FROM_YOUR_MARKET_LIST)

        assertThat(marketListComponent).isNotNull()
        with(marketListComponent!!) {
            assertThat(loggingData?.componentName).isEqualTo(FROM_YOUR_MARKET_LIST)
            assertThat(carouselComponent).isNotNull()
            assertThat(carouselComponent?.tiles?.size).isGreaterThanOrEqualTo(BRAND_COUNT_ON_MARKET_LIST)
        }
    }

    @Test
    fun `market homepage does not render from your market list with fewer than minimum brands`() {
        val brandToken = createBrandAndPromo()
        retailerUser.addBrandsToMarketList(setOf(brandToken), FAIRE_MARKET_JULY_2024)

        val viewLayout = retailerUser.getHomepageSDUIViewLayout()
        val marketListComponent = viewLayout.getComponentByName(FROM_YOUR_MARKET_LIST)

        assertThat(marketListComponent).isNull()
    }

    private fun createBrandAndPromo(): Token<BRAND> {
        val brand = testSetupHelper.createBrand()
        testSetupHelper.createMarketPromoCollection(
            brandToken = brand.token,
            overrideLegacyEventType = FAIRE_MARKET_JULY_2024,
            productShipAvailability = ALL_PRODUCTS,
            childPromos = listOf(
                BrandPromoEvent(
                    token = Token.generate(),
                    minimumCents = 10_000L,
                    freeShipping = false,
                    discountBps = 1_000L,
                    discountCents = null,
                    productToken = null,
                    countries = setOf(),
                    countryGroups = setOf(),
                    orderIndex = null,
                    currency = USD,
                    discountAmounts = listOf(),
                ),
            ),
        )
        return brand.token
    }
}
