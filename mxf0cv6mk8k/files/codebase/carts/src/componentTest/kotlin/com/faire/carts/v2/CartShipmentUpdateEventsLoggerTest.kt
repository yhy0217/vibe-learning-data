package com.faire.carts.v2

import com.faire.FakeInalyticsServiceClientModule
import com.faire.TestInalyticsServiceClient
import com.faire.app.AppHeaders.APP_OS_IOS
import com.faire.carts.UpdateCartResultAndLoggingData
import com.faire.carts.UpdateCartResultAndLoggingData.BrandData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.core.env.FakeEnvModule
import com.faire.core.gson.adapters.CommonGsonAdaptersModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.RequestInformation
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.Clock
import com.faire.core.time.TestClockModule
import com.faire.metrics.NoOpMetricsModule
import com.faire.proto.carts.ShipmentGroup
import com.faire.proto.carts.UpdateCartResponseV2
import com.faire.proto.logging.Surface
import com.faire.proto.user_event_types.AppPlatform
import com.faire.proto.user_event_types.CartShipmentUpdateEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.LocalDate
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class CartShipmentUpdateEventsLoggerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeInalyticsServiceClientModule)
            install(TestClockModule())
            install(FakeEnvModule)
            install(NoOpMetricsModule)
            install(ActionScopedRequestInformationModule)
            install(ActionScopedHttpServletRequestModule)
            install(CommonGsonAdaptersModule)
        }
    }

    @Inject
    private lateinit var inalyticsServiceClient: TestInalyticsServiceClient

    @Inject
    private lateinit var shipmentUpdateEventsLogger: CartShipmentUpdateEventsLogger

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var clock: Clock

    private val shipmentUpdateEventKey = "cart-cart_shipment_update-action_category_edit"
    private val testAppVersion = "1.2.3"
    private val cartToken = Token.generate<CART>().id
    private val editedKey = BrandCartShipmentKey(isPreorder = true, shipDate = LocalDate(2026, 12, 1))
    private val otherKey = BrandCartShipmentKey(isPreorder = false, shipDate = null)
    private val featuredShipmentKeysByIdentifier = mutableMapOf<String, Set<BrandCartShipmentKey>>()

    @Test
    fun `logCartShipmentUpdateEvents publishes the edited shipment snapshot`() {
        val brandData = createBrandData()
        val shipmentGroup = createShipmentGroup(brandData, editedKey, amountBelowMinimumCents = 2_500L)

        actionScopedRequestInformationProvider.asMobileClient(appOs = APP_OS_IOS, appVersion = testAppVersion, enterActionScope = true) {
            logUpdate(brandData to shipmentGroup)
        }

        val capturedEvents = inalyticsServiceClient.getAllCapturedEventRequests()
        assertThat(capturedEvents).hasSize(1)
        with(capturedEvents.single()) {
            assertThat(eventKey).isEqualTo(shipmentUpdateEventKey)
            assertThat(clientCreatedAt).isEqualTo(clock.currentTimeMillis())
            assertThat(surface).isEqualTo(Surface.CART)
            assertThat(appPlatform).isEqualTo(AppPlatform.IOS)
            assertThat(appVersion).isEqualTo(testAppVersion)
            assertThat(eventModel?.cartShipmentUpdateEvent).isEqualTo(
                CartShipmentUpdateEvent(
                    brandToken = brandData.brandToken.id,
                    cartToken = cartToken,
                    shipmentGroupIdentifier = shipmentGroup.identifier,
                    isPreorder = true,
                    expectedShipDate = shipmentGroup.expectedShipDate,
                    isMinimumMet = false,
                ),
            )
        }
    }

    @Test
    fun `logCartShipmentUpdateEvents reports minimum met when the shipment is at or above the minimum`() {
        val atMinimum = createBrandData()
        val aboveMinimum = createBrandData()

        logUpdate(
            atMinimum to createShipmentGroup(atMinimum, editedKey, amountBelowMinimumCents = 0L),
            aboveMinimum to createShipmentGroup(aboveMinimum, editedKey, amountBelowMinimumCents = -1_000L),
        )

        assertThat(capturedShipmentEvents().map { it.isMinimumMet }).containsExactly(true, true)
    }

    @Test
    fun `logCartShipmentUpdateEvents skips brands without a shipment group`() {
        val withGroup = createBrandData()
        val withoutGroup = createBrandData()

        logUpdate(
            withGroup to createShipmentGroup(withGroup, editedKey),
            withoutGroup to null,
        )

        assertThat(capturedShipmentEvents().map { it.brandToken }).containsExactly(withGroup.brandToken.id)
    }

    @Test
    fun `logCartShipmentUpdateEvents logs the edited shipment as not met when the edit emptied it`() {
        val brandData = createBrandData()
        val fallbackGroup = createShipmentGroup(brandData, otherKey, amountBelowMinimumCents = -1_000L)

        logUpdate(brandData to fallbackGroup)

        assertThat(capturedShipmentEvents()).containsExactly(
            CartShipmentUpdateEvent(
                brandToken = brandData.brandToken.id,
                cartToken = cartToken,
                shipmentGroupIdentifier = editedKey.identifier(brandData.brandCartToken),
                isPreorder = true,
                isMinimumMet = false,
            ),
        )
    }

    @Test
    fun `logCartShipmentUpdateEvents logs the featured shipment when the edited preorder merged into it`() {
        val brandData = createBrandData()
        val inStockGroup = createShipmentGroup(
            brandData,
            otherKey,
            amountBelowMinimumCents = -1_000L,
            mergedKeys = setOf(editedKey),
        )

        logUpdate(brandData to inStockGroup)

        assertThat(capturedShipmentEvents()).containsExactly(
            CartShipmentUpdateEvent(
                brandToken = brandData.brandToken.id,
                cartToken = cartToken,
                shipmentGroupIdentifier = otherKey.identifier(brandData.brandCartToken),
                isPreorder = false,
                expectedShipDate = inStockGroup.expectedShipDate,
                isMinimumMet = true,
            ),
        )
    }

    @Test
    fun `logCartShipmentUpdateEvents does not log if request is synthetic`() {
        val brandData = createBrandData()

        actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            headers = mapOf(
                RequestInformation.IS_SYNTHETIC_REQUEST to "true",
            ),
        ) {
            logUpdate(brandData to createShipmentGroup(brandData, editedKey))
        }

        assertThat(inalyticsServiceClient.getAllCapturedEventRequests()).isEmpty()
    }

    private fun logUpdate(vararg brandUpdates: Pair<BrandData, ShipmentGroup?>) {
        val updateResult = UpdateCartResultAndLoggingData(
            brandData = brandUpdates.map { it.first },
            cartItemsData = setOf(),
        )
        val response = UpdateCartResponseV2(
            token = cartToken,
            updatedBrandData = brandUpdates.map { (brandData, shipmentGroup) ->
                UpdateCartResponseV2.UpdatedBrandData(
                    brandToken = brandData.brandToken.id,
                    updatedShipmentGroup = shipmentGroup,
                )
            },
        )
        shipmentUpdateEventsLogger.logCartShipmentUpdateEvents(
            updateResult = updateResult,
            response = response,
            featuredShipmentKeysByBrand = brandUpdates
                .mapNotNull { (brandData, shipmentGroup) ->
                    shipmentGroup?.let { brandData.brandToken to featuredShipmentKeysByIdentifier.getValue(it.identifier!!) }
                }
                .toMap(),
        )
    }

    private fun capturedShipmentEvents(): List<CartShipmentUpdateEvent> {
        return inalyticsServiceClient.getAllCapturedEventRequests().map { it.eventModel!!.cartShipmentUpdateEvent!! }
    }

    private fun createBrandData(): BrandData {
        val zero = moneyOf(0L, CurrencyUnit.USD)
        return BrandData(
            brandCartToken = Token.generate<BRAND_CART>(),
            brandToken = Token.generate<BRAND>(),
            amountAdded = zero,
            amountTotal = zero,
            amountAddedByCartItem = mapOf(),
            updatedCartItems = setOf(),
            previouslyLastUpdatedByRetailerAt = null,
            editedShipmentKeys = setOf(editedKey),
        )
    }

    private fun createShipmentGroup(
        brandData: BrandData,
        key: BrandCartShipmentKey,
        amountBelowMinimumCents: Long = 0L,
        mergedKeys: Set<BrandCartShipmentKey> = setOf(),
    ): ShipmentGroup {
        val identifier = key.identifier(brandData.brandCartToken)
        featuredShipmentKeysByIdentifier[identifier] = mergedKeys + key
        return ShipmentGroup(
            identifier = identifier,
            isPreorder = key.isPreorder,
            expectedShipDate = 1_700_000_000_000L,
            amountBelowMinimum = moneyOf(amountBelowMinimumCents, CurrencyUnit.USD),
        )
    }
}
