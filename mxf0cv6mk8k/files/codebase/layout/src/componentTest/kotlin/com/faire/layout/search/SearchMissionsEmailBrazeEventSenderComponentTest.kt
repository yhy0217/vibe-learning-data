package com.faire.layout.search

import com.faire.common.Token
import com.faire.comms_planner.braze.eventsender.BrazeCompilationResult
import com.faire.comms_planner.braze.eventsender.BrazeEventResult
import com.faire.comms_planner.braze.eventsender.BrazeEventService
import com.faire.core.event.NoopEventPublisherModule
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.LayoutComponentTestModule
import com.faire.layout.braze.LayoutBrazeModule
import com.faire.localization.LocaleKey
import com.faire.vendor.braze.BrazeEventName
import com.faire.vendor.braze.BrazeIdentity
import com.faire.vendor.braze.client_data.SearchMissionEmailMissionData
import com.faire.vendor.braze.client_data.SearchMissionEmailProductData
import com.faire.vendor.braze.client_data.SearchMissionsEmailData
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.SEARCH)
internal class SearchMissionsEmailBrazeEventSenderComponentTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(LayoutComponentTestModule(installSettingsModules = true))
            install(TestJobPublisherModule())
            install(NoopEventPublisherModule)
            install(LayoutBrazeModule)
        }
    }

    @Inject
    private lateinit var sender: SearchMissionsEmailBrazeEventSender

    @Inject
    private lateinit var brazeEventService: BrazeEventService

    @Inject
    private lateinit var gson: Gson

    @Test
    fun `SEARCH_MISSIONS_EMAIL is registered to the sender and compiles successfully`() {
        val result = brazeEventService.compileAndSendWithLocale(
            brazeIdentity = BrazeIdentity.UserToken(Token.generate()),
            eventName = BrazeEventName.SEARCH_MISSIONS_EMAIL,
            eventParametersJson = gson.toJson(SearchMissionsEmailEventParameters(payload(missionCount = 1))),
            localeKey = LocaleKey.ENGLISH,
            currencyLocaleKey = null,
        )

        assertThat(result).isEqualTo(BrazeEventResult.Success)
    }

    @Test
    fun `compile returns Success with mission and product payload`() {
        val payload = payload(missionCount = 3)

        val result = sender.compile(SearchMissionsEmailEventParameters(payload))

        assertThat(result).isInstanceOf(BrazeCompilationResult.Success::class.java)
        val properties = (result as BrazeCompilationResult.Success).properties
        assertThat(properties.searchMissionsEmailData).isEqualTo(payload)
    }

    @Test
    fun `compile returns Skip when there are no missions`() {
        val result = sender.compile(SearchMissionsEmailEventParameters(payload(missionCount = 0)))

        assertThat(result).isInstanceOf(BrazeCompilationResult.Skip::class.java)
    }
    private fun payload(missionCount: Int): SearchMissionsEmailData {
        return SearchMissionsEmailData(
            missions = (1..missionCount).map { index ->
                SearchMissionEmailMissionData(
                    token = "sm_$index",
                    summary = "Candles $index",
                    basisQueries = listOf("candles", "taper candles"),
                    missionUrl = "https://www.faire.com/search?mission=sm_$index",
                    products = listOf(
                        SearchMissionEmailProductData(
                            token = "p_$index",
                            name = "Taper Candle",
                            brand = "Glow Co",
                            brandToken = "b_$index",
                            image = "https://cdn.faire.com/p_$index.jpg",
                            wholesalePrice = "$12.00",
                            productUrl = "https://www.faire.com/product/p_$index",
                        ),
                    ),
                )
            },
            retailerCurrency = "USD",
        )
    }
}
