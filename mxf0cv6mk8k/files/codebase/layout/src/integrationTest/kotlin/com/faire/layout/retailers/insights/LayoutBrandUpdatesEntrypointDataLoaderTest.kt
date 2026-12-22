package com.faire.layout.retailers.insights

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.retailers.RetailerBrandInsightPreferenceEvent
import com.faire.retailers.insights.LayoutBrandUpdatesEntrypointDataLoader
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.INSIGHTS_UPDATES_HUB)
internal class LayoutBrandUpdatesEntrypointDataLoaderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var dataLoader: LayoutBrandUpdatesEntrypointDataLoader

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `returns false when retailer has no followed brands or insights`() {
        val retailerToken = Token.generate<RETAILER>()

        assertThat(dataLoader.hasAnyBrandUpdates(retailerToken)).isFalse()
    }

    @Test
    fun `returns true when retailer has an insight from a followed brand`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createRetailerBrandFollow(retailerToken = retailerToken, brandToken = brandToken)
        testSetupHelper.createRetailerBrandInsight(retailerToken = retailerToken, brandToken = brandToken)

        assertThat(dataLoader.hasAnyBrandUpdates(retailerToken)).isTrue()
    }

    @Test
    fun `muted follows do not hide an eligible insight from another brand`() {
        val retailerToken = Token.generate<RETAILER>()
        val mutedBrand = Token.generate<BRAND>()
        testSetupHelper.createRetailerBrandFollow(retailerToken = retailerToken, brandToken = mutedBrand)
        testSetupHelper.createRetailerBrandInsight(retailerToken = retailerToken, brandToken = mutedBrand)
        eventBus.simulatePublish(
            RetailerBrandInsightPreferenceEvent(
                retailerToken = retailerToken,
                brandToken = mutedBrand,
                isMuted = true,
                version = 1L,
            ),
        )
        assertThat(dataLoader.hasAnyBrandUpdates(retailerToken)).isFalse()

        val eligibleBrand = Token.generate<BRAND>()
        testSetupHelper.createRetailerBrandFollow(retailerToken = retailerToken, brandToken = eligibleBrand)
        testSetupHelper.createRetailerBrandInsight(retailerToken = retailerToken, brandToken = eligibleBrand)

        assertThat(dataLoader.hasAnyBrandUpdates(retailerToken)).isTrue()
    }
}
