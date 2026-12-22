package com.faire.carts.v2

import com.faire.FakeInalyticsServiceClientModule
import com.faire.TestInalyticsServiceClient
import com.faire.app.AppHeaders.APP_OS_IOS
import com.faire.carts.CartSetting.ENABLE_CART_ITEM_CHECKOUT_EVENT_LOGGING_261117
import com.faire.carts.v2.CheckoutCartResultAndLoggingData.CheckedOutCartLoggingData
import com.faire.common.Token
import com.faire.core.env.FakeEnvModule
import com.faire.core.gson.adapters.CommonGsonAdaptersModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.RequestInformation
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.Clock
import com.faire.core.time.TestClockModule
import com.faire.metrics.NoOpMetricsModule
import com.faire.proto.logging.Surface
import com.faire.proto.user_event_types.AppPlatform
import com.faire.proto.user_event_types.CartItemCheckoutEvent
import com.faire.settings.FakeSettings
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class CartCheckoutEventsLoggerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeInalyticsServiceClientModule)
            install(TestClockModule())
            install(FakeEnvModule)
            install(NoOpMetricsModule)
            install(ActionScopedRequestInformationModule)
            install(ActionScopedHttpServletRequestModule)
            install(FakeSettings.createModule())
            install(CommonGsonAdaptersModule)
        }
    }

    @Inject
    private lateinit var inalyticsServiceClient: TestInalyticsServiceClient

    @Inject
    private lateinit var cartCheckoutEventsLogger: CartCheckoutEventsLogger

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val cartItemCheckoutEventKey = "cart-cart_item_checkout_event-action_category_unknown"
    private val testAppVersion = "1.2.3"

    @Test
    fun `logCartCheckoutEvent publishes one event per checked out cart item`() {
        val checkedOutCartLoggingData = listOf(createCheckedOutCartLoggingData(), createCheckedOutCartLoggingData())

        actionScopedRequestInformationProvider.asMobileClient(appOs = APP_OS_IOS, appVersion = testAppVersion, enterActionScope = true) {
            cartCheckoutEventsLogger.logCartCheckoutEvent(createResult(checkedOutCartLoggingData))
        }

        val capturedEvents = inalyticsServiceClient.getAllCapturedEventRequests()
        assertThat(capturedEvents).allSatisfy { event ->
            with(event) {
                assertThat(eventKey).isEqualTo(cartItemCheckoutEventKey)
                assertThat(clientCreatedAt).isEqualTo(clock.currentTimeMillis())
                assertThat(surface).isEqualTo(Surface.SURFACE_UNKNOWN)
                assertThat(appPlatform).isEqualTo(AppPlatform.IOS)
                assertThat(appVersion).isEqualTo(testAppVersion)
            }
        }
        assertThat(capturedEvents.map { it.eventModel?.cartItemCheckoutEvent }).containsExactlyInAnyOrderElementsOf(
            checkedOutCartLoggingData.map { checkedOutCartItem ->
                CartItemCheckoutEvent(
                    retailerToken = checkedOutCartItem.retailerToken?.id,
                    productToken = checkedOutCartItem.productToken.id,
                    cartItemToken = checkedOutCartItem.cartItemToken.id,
                    checkedOutAt = checkedOutCartItem.checkedOutAt,
                )
            },
        )
    }

    @Test
    fun `logCartCheckoutEvent does not log if request is synthetic`() {
        actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            headers = mapOf(
                RequestInformation.IS_SYNTHETIC_REQUEST to "true",
            ),
        ) {
            cartCheckoutEventsLogger.logCartCheckoutEvent(createResult(listOf(createCheckedOutCartLoggingData())))
        }

        assertThat(inalyticsServiceClient.getAllCapturedEventRequests()).isEmpty()
    }

    @Test
    fun `logCartCheckoutEvent does not log if setting is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_CART_ITEM_CHECKOUT_EVENT_LOGGING_261117, false)

        cartCheckoutEventsLogger.logCartCheckoutEvent(createResult(listOf(createCheckedOutCartLoggingData())))

        assertThat(inalyticsServiceClient.getAllCapturedEventRequests()).isEmpty()
    }

    private fun createResult(checkedOutCartLoggingData: List<CheckedOutCartLoggingData>): CheckoutCartResultAndLoggingData {
        return CheckoutCartResultAndLoggingData(
            resultCartToken = Token.generate(),
            newLeftBehindBrandCartTokens = listOf(),
            checkedOutCartLoggingData = checkedOutCartLoggingData,
        )
    }

    private fun createCheckedOutCartLoggingData(): CheckedOutCartLoggingData {
        return CheckedOutCartLoggingData(
            retailerToken = Token.generate(),
            productToken = Token.generate(),
            cartItemToken = Token.generate(),
            checkedOutAt = clock.currentTimeMillis(),
        )
    }
}
