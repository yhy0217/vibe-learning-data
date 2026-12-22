package com.faire.carts.v2

import com.faire.FakeInalyticsServiceClientModule
import com.faire.TestInalyticsServiceClient
import com.faire.app.AppHeaders.APP_OS_IOS
import com.faire.carts.CartItemForTotalPriceConversion
import com.faire.carts.UpdateCartClientLoggingData
import com.faire.carts.UpdateCartResultAndLoggingData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.env.FakeEnvModule
import com.faire.core.gson.adapters.CommonGsonAdaptersModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.RequestInformation
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClockModule
import com.faire.metrics.NoOpMetricsModule
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.TestMoneyChangerModule
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.logging.Surface
import com.faire.proto.logging.SurfaceVariant
import com.faire.proto.user_event_types.AppPlatform
import com.faire.proto.user_event_types.CartItemUpdateEvent
import com.faire.settings.FakeSettings
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class CartClientEventsLoggerTest {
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
            install(TestMoneyChangerModule)
            bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
        }
    }

    @Inject
    private lateinit var inalyticsServiceClient: TestInalyticsServiceClient

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @Inject
    private lateinit var cartClientEventsLogger: CartClientEventsLogger

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private val cartChangeEventKey = "product_tile-cart_update-action_category_edit"
    private val testAppVersion = "1.2.3"

    @Test
    fun `logCartUpdateEvent publishes events for each cart item`() {
        // Create two cart items for the same brand, from different surfaces.
        val brandToken = Token.generate<BRAND>()
        val cartItem1 = createCartItem(
            brandToken = brandToken,
            quantity = 3L,
            loggingData = UpdateCartClientLoggingData(
                surface = Surface.BRAND_PAGE,
                surfaceVariant = null,
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_SIDE_CART,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
                surfaceViewId = "view-id-123",
                dataFetchIds = listOf("fetch-id-456"),
                dataFetchCandidateId = "candidate-id-789",
            ),
        )
        val cartItem2 = createCartItem(
            brandToken = brandToken,
            quantity = 5L,
            loggingData = UpdateCartClientLoggingData(
                surface = Surface.SEARCH_PRODUCT_RESULTS,
                surfaceVariant = SurfaceVariant(
                    searchQuery = "test query",
                ),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.PRODUCT_EVERGREEN_PREORDERS,
                    productContainerVariant = ProductContainerVariant.PRODUCT_EVERGREEN_PREORDERS_CAROUSEL,
                ),
                surfaceViewId = "view-id-111",
                dataFetchIds = listOf("fetch-id-222"),
                dataFetchCandidateId = "candidate-id-333",
            ),
        )
        val updateResult = UpdateCartResultAndLoggingData(
            brandData = listOf(),
            cartItemsData = setOf(cartItem1, cartItem2),
        )

        actionScopedRequestInformationProvider.asMobileClient(appOs = APP_OS_IOS, appVersion = testAppVersion, enterActionScope = true) {
            cartClientEventsLogger.logCartUpdateEvent(updateResult)
        }

        val capturedEvents = inalyticsServiceClient.getAllCapturedEventRequests()
        assertThat(capturedEvents).hasSize(2)

        // Check common fields for both events
        assertThat(capturedEvents).allSatisfy { event ->
            with(event) {
                assertThat(eventKey).isEqualTo(cartChangeEventKey)
                assertThat(appPlatform).isEqualTo(AppPlatform.IOS)
                assertThat(appVersion).isEqualTo(testAppVersion)
            }
        }

        // Check fields that differ per event
        assertThat(capturedEvents.map { it.eventModel?.cartItemUpdateEvent?.cartItemToken }).containsExactlyInAnyOrder(
            cartItem1.cartItemToken.id,
            cartItem2.cartItemToken.id,
        )

        val event1 = capturedEvents.first { it.eventModel?.cartItemUpdateEvent?.cartItemToken == cartItem1.cartItemToken.id }
        assertThat(event1).isNotNull()
        with(event1) {
            assertThat(surface).isEqualTo(cartItem1.loggingData.surface)
            assertThat(surfaceVariant).isEqualTo(cartItem1.loggingData.surfaceVariant)
        }

        val event1CustomEventData = event1.eventModel?.cartItemUpdateEvent
        assertThat(event1CustomEventData).isNotNull()
        with(event1CustomEventData!!) {
            assertThat(cartItemToken).isEqualTo(cartItem1.cartItemToken.id)
            assertThat(productToken).isEqualTo(cartItem1.productToken.id)
            assertThat(productOptionToken).isEqualTo(cartItem1.productOptionToken.id)
            assertThat(quantityInCart).isEqualTo(3L)
            val containerDefinition = productContainerDefinition!!
            assertThat(containerDefinition.productSurfaceContainer)
                .isEqualTo(cartItem1.loggingData.productContainerDefinition?.productSurfaceContainer)
            assertThat(containerDefinition.productContainerVariant)
                .isEqualTo(cartItem1.loggingData.productContainerDefinition?.productContainerVariant)
            assertThat(surfaceViewId).isEqualTo(cartItem1.loggingData.surfaceViewId)
            assertThat(dataFetchId).containsExactlyInAnyOrderElementsOf(cartItem1.loggingData.dataFetchIds)
            assertThat(dataFetchCandidateId).isEqualTo(cartItem1.loggingData.dataFetchCandidateId)
        }

        val event2 = capturedEvents.first { it.eventModel?.cartItemUpdateEvent?.cartItemToken == cartItem2.cartItemToken.id }
        assertThat(event2).isNotNull()
        with(event2) {
            assertThat(surface).isEqualTo(cartItem2.loggingData.surface)
            assertThat(surfaceVariant).isEqualTo(cartItem2.loggingData.surfaceVariant)
        }

        val event2CustomEventData = event2.eventModel?.cartItemUpdateEvent
        assertThat(event2CustomEventData).isNotNull()
        with(event2CustomEventData!!) {
            assertThat(cartItemToken).isEqualTo(cartItem2.cartItemToken.id)
            assertThat(productToken).isEqualTo(cartItem2.productToken.id)
            assertThat(productOptionToken).isEqualTo(cartItem2.productOptionToken.id)
            assertThat(quantityInCart).isEqualTo(5L)
            val containerDefinition = productContainerDefinition!!
            assertThat(containerDefinition.productSurfaceContainer)
                .isEqualTo(cartItem2.loggingData.productContainerDefinition?.productSurfaceContainer)
            assertThat(containerDefinition.productContainerVariant)
                .isEqualTo(cartItem2.loggingData.productContainerDefinition?.productContainerVariant)
            assertThat(surfaceViewId).isEqualTo(cartItem2.loggingData.surfaceViewId)
            assertThat(dataFetchId).containsExactlyInAnyOrderElementsOf(cartItem2.loggingData.dataFetchIds)
            assertThat(dataFetchCandidateId).isEqualTo(cartItem2.loggingData.dataFetchCandidateId)
        }
    }

    @Test
    fun `logCartUpdateEvent handles null optional fields`() {
        val cartItem = createCartItem()
        val updateResult = UpdateCartResultAndLoggingData(
            brandData = listOf(),
            cartItemsData = setOf(cartItem),
        )

        cartClientEventsLogger.logCartUpdateEvent(updateResult)

        val capturedEvents = inalyticsServiceClient.getAllCapturedEventRequests()
        assertThat(capturedEvents).hasSize(1)

        val loggedEvent = capturedEvents.first()
        assertThat(loggedEvent).isNotNull()
        with(loggedEvent) {
            assertThat(eventKey).isEqualTo(cartChangeEventKey)
            assertThat(appPlatform).isNull()
            assertThat(appVersion).isBlank()
            assertThat(surface).isNull()
            assertThat(surfaceVariant).isNull()
        }

        val loggedEventCustomData = loggedEvent.eventModel?.cartItemUpdateEvent
        assertThat(loggedEventCustomData).isNotNull()
        with(loggedEventCustomData!!) {
            assertThat(cartItemToken).isEqualTo(cartItem.cartItemToken.id)
            assertThat(productToken).isEqualTo(cartItem.productToken.id)
            assertThat(productOptionToken).isEqualTo(cartItem.productOptionToken.id)
            assertThat(quantityInCart).isEqualTo(cartItem.quantityInCart)
            assertThat(productContainerDefinition).isNull()
            assertThat(surfaceViewId).isNull()
            assertThat(dataFetchId).isEmpty()
            assertThat(dataFetchCandidateId).isNull()
        }
    }

    @Test
    fun `logCartUpdateEvent does not log if there are no cart items changed`() {
        val updateResult = UpdateCartResultAndLoggingData(
            brandData = listOf(),
            cartItemsData = setOf(),
        )

        cartClientEventsLogger.logCartUpdateEvent(updateResult)

        val capturedEvents = inalyticsServiceClient.getAllCapturedEventRequests()
        assertThat(capturedEvents).isEmpty()
    }

    @Test
    fun `logCartUpdateEvent continues even if inalytics call fails`() {
        val updateResult = UpdateCartResultAndLoggingData(
            brandData = listOf(),
            cartItemsData = setOf(createCartItem()),
        )

        inalyticsServiceClient.setNextException(Exception("Inalytics failure"))
        assertDoesNotThrow {
            cartClientEventsLogger.logCartUpdateEvent(updateResult)
        }
    }

    @Test
    fun `logCartUpdateEvent does not log if request is synthetic`() {
        val updateResult = UpdateCartResultAndLoggingData(
            brandData = listOf(),
            cartItemsData = setOf(createCartItem()),
        )

        actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            headers = mapOf(
                RequestInformation.IS_SYNTHETIC_REQUEST to "true",
            ),
        ) {
            cartClientEventsLogger.logCartUpdateEvent(updateResult)
        }

        val capturedEvents = inalyticsServiceClient.getAllCapturedEventRequests()
        assertThat(capturedEvents).isEmpty()
    }

    @Test
    fun `logCartUpdateEvent includes previous quantity, saved for later state, and total price`() {
        val cartItem = createCartItem(
            quantity = 4L,
            previousQuantity = 2L,
            savedForLater = true,
            previousSavedForLater = false,
            totalPrice = CartItemForTotalPriceConversion(
                price = moneyOf(12_00L, USD),
                quantity = 4L,
                includesTester = false,
                testerPrice = moneyOf(0L, USD),
            ),
        )
        val updateResult = UpdateCartResultAndLoggingData(
            brandData = listOf(),
            cartItemsData = setOf(cartItem),
        )

        cartClientEventsLogger.logCartUpdateEvent(updateResult)

        val loggedEvent = inalyticsServiceClient.getAllCapturedEventRequests().single().eventModel?.cartItemUpdateEvent
        assertThat(loggedEvent).isNotNull()
        with(loggedEvent!!) {
            assertThat(quantityInCart).isEqualTo(4L)
            assertThat(previousQuantityInCart).isEqualTo(2L)
            assertThat(savedForLater).isTrue()
            assertThat(previousSavedForLater).isFalse()
            assertThat(itemTotalUsd).isEqualToUSD(48_00L)
        }
    }

    @Test
    fun `logCartUpdateEvent converts total price to USD cents`() {
        conversionRateRetriever.configureRate(GBP, USD, 1.25)
        val cartItem = createCartItem(
            quantity = 2L,
            totalPrice = CartItemForTotalPriceConversion(
                price = moneyOf(10_00L, GBP),
                quantity = 2L,
                includesTester = false,
                testerPrice = moneyOf(0L, GBP),
            ),
        )

        cartClientEventsLogger.logCartUpdateEvent(
            UpdateCartResultAndLoggingData(brandData = listOf(), cartItemsData = setOf(cartItem)),
        )

        assertThat(getSingleLoggedCartItemUpdateEvent().itemTotalUsd).isEqualToUSD(25_00L)
    }

    @Test
    fun `logCartUpdateEvent logs zero total price for removed items`() {
        val cartItem = createCartItem(
            quantity = 0L,
            previousQuantity = 3L,
            totalPrice = CartItemForTotalPriceConversion(
                price = moneyOf(10_00L, USD),
                quantity = 0L,
                includesTester = true,
                testerPrice = moneyOf(5_00L, USD),
            ),
        )

        cartClientEventsLogger.logCartUpdateEvent(
            UpdateCartResultAndLoggingData(brandData = listOf(), cartItemsData = setOf(cartItem)),
        )

        assertThat(getSingleLoggedCartItemUpdateEvent().itemTotalUsd).isEqualToUSD(0L)
    }

    @Test
    fun `logCartUpdateEvent leaves total price unset when no conversion rate exists`() {
        val inr = CurrencyUnit.of("INR")
        val cartItem = createCartItem(
            quantity = 2L,
            totalPrice = CartItemForTotalPriceConversion(
                price = moneyOf(100_00L, inr),
                quantity = 2L,
                includesTester = false,
                testerPrice = moneyOf(0L, inr),
            ),
        )

        cartClientEventsLogger.logCartUpdateEvent(
            UpdateCartResultAndLoggingData(brandData = listOf(), cartItemsData = setOf(cartItem)),
        )

        with(getSingleLoggedCartItemUpdateEvent()) {
            assertThat(quantityInCart).isEqualTo(2L)
            assertThat(itemTotalUsd).isNull()
        }
    }

    private fun getSingleLoggedCartItemUpdateEvent(): CartItemUpdateEvent {
        return inalyticsServiceClient.getAllCapturedEventRequests().single().eventModel!!.cartItemUpdateEvent!!
    }

    private fun createCartItem(
        brandToken: Token<BRAND> = Token.generate<BRAND>(),
        quantity: Long = 1L,
        previousQuantity: Long = 0L,
        savedForLater: Boolean = false,
        previousSavedForLater: Boolean = false,
        totalPrice: CartItemForTotalPriceConversion = CartItemForTotalPriceConversion(
            price = moneyOf(0L, USD),
            quantity = quantity,
            includesTester = false,
            testerPrice = moneyOf(0L, USD),
        ),
        loggingData: UpdateCartClientLoggingData = createEmptyLoggingData(),
    ): UpdateCartResultAndLoggingData.UpdatedCartItemData {
        return UpdateCartResultAndLoggingData.UpdatedCartItemData(
            cartItemToken = Token.generate<CART_ITEM>(),
            brandToken = brandToken,
            productToken = Token.generate<PRODUCT>(),
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            quantityInCart = quantity,
            previousQuantityInCart = previousQuantity,
            savedForLater = savedForLater,
            previousSavedForLater = previousSavedForLater,
            totalPrice = totalPrice,
            loggingData = loggingData,
        )
    }

    private fun createEmptyLoggingData(): UpdateCartClientLoggingData {
        return UpdateCartClientLoggingData(
            surface = null,
            surfaceVariant = null,
            productContainerDefinition = null,
            surfaceViewId = null,
            dataFetchIds = listOf(),
            dataFetchCandidateId = null,
        )
    }
}
