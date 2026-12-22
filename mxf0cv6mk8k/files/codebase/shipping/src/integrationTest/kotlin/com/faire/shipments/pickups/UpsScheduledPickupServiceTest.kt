package com.faire.shipments.pickups

import com.faire.address.AddressFixtures.FRANCE_ADDRESS
import com.faire.address.AddressFixtures.FRANCE_ADDRESS_MARSEILLE
import com.faire.address.AddressFixtures.UK_ADDRESS
import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToEUR
import com.faire.core.money.isEqualToGBP
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.RecordedMetrics
import com.faire.core.time.TestClock
import com.faire.proto.data.Address
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.shipping.ScheduledPickupShipment.PickupState
import com.faire.proto.shipping.api.ShipmentPickupCarrier.UPS
import com.faire.proto.shipping.api.ShipmentPickupInfo
import com.faire.proto.shipping.api.ShipmentPickupLocation
import com.faire.proto.shipping.api.ShipmentPickupRate
import com.faire.proto.shipping.api.ShipmentPickupWindow
import com.faire.proto.ups.UpsErrorResponse.Response.Error
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting.ENABLE_LONG_NAME_FOR_STATE_PROVINCE_UPS_PICKUP_ADDRESS
import com.faire.shipments.metrics.PickupCancelledMetric
import com.faire.shipments.metrics.PickupCreatedMetric
import com.faire.shipments.metrics.PickupRateRequestedMetric
import com.faire.shipments.pickups.ScheduledPickupTestHelper.PickupOrder
import com.faire.shipping.TestShippingAppModule
import com.faire.vendor.ups.ShipmentPickupServiceException
import com.faire.vendor.ups.api.FakeUpsServiceApi
import com.faire.vendor.ups.api.UpsServiceAccount
import com.faire.vendor.ups.api.UpsServiceApi
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.currency.CurrencyUnit as ProtoCurrencyUnit

private const val PARIS_TIMEZONE = "Europe/Paris"
private const val LONDON_TIMEZONE = "Europe/London"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class UpsScheduledPickupServiceTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var scheduledPickupService: ScheduledPickupService

    @Inject
    private lateinit var pickupTestHelper: ScheduledPickupTestHelper

    @Inject
    private lateinit var upsServiceApis: Map<UpsServiceAccount, @JvmSuppressWildcards UpsServiceApi>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandToken: Token<BRAND>
    private lateinit var francePickupAddress: Address
    private lateinit var ukPickupAddress: Address

    @BeforeEach
    fun setUp() {
        RecordedMetrics.clear()
        upsServiceApis.values.filterIsInstance<FakeUpsServiceApi>().forEach { it.reset() }
        brandToken = pickupTestHelper.createBrand()
        francePickupAddress = pickupTestHelper.createPickupAddress(FRANCE_ADDRESS)
        ukPickupAddress = pickupTestHelper.createPickupAddress(UK_ADDRESS)
    }

    @Test
    fun `shipment metrics are recorded when getting pickup rate for UPS`() {
        val pickupRate = getPickupRate(ukPickupAddress, brandCurrency = CurrencyUnit.GBP)

        assertThat(pickupRate.pickupCost!!).isEqualToGBP(1_00)
        assertThatMetric(PickupRateRequestedMetric)
            .withLabels(
                PickupRateRequestedMetric.Labels.PICKUP_COUNTRY withValue ISO3166Alpha3.GBR,
                PickupRateRequestedMetric.Labels.PICKUP_CARRIER withValue UPS,
                PickupRateRequestedMetric.Labels.PICKUP_RATE_CURRENCY withValue ProtoCurrencyUnit.GBP,
            )
            .hasCountOf(1)
    }

    @Test
    fun `get pickup rate with UPS in UK`() {
        val pickupRate = getPickupRate(ukPickupAddress, brandCurrency = CurrencyUnit.EUR)

        assertThat(pickupRate.pickupCost?.amountCents).isNotZero()
        // BO currency is EUR, overriding UPS currency of GBP
        assertThat(pickupRate.pickupCost?.currency).isEqualTo(CurrencyUnit.EUR.toString())
    }

    @Test
    fun `get pickup rate with UPS in France`() {
        val pickupRate = getPickupRate(francePickupAddress, brandCurrency = CurrencyUnit.EUR)

        assertThat(pickupRate.pickupCost!!).isEqualToEUR(1_15)
    }

    @Test
    fun `creates a new pickup when an existing pickup does not exist with UPS`() {
        val shipmentPickupInfo = createPickup(newPickupOrder(), brandCurrency = CurrencyUnit.EUR)

        pickupTestHelper.assertScheduledPickup(shipmentPickupInfo) {
            assertThat(scheduledPickupShipments).hasSize(1)
            assertThat(timeZone).isEqualTo(DateTimeZone.forID(PARIS_TIMEZONE))
            assertThat(currency).isEqualTo(CurrencyUnit.EUR) // converted from GBP
            assertThat(costCents).isEqualTo(1_15L)
        }
    }

    @Test
    fun `shipment metrics are recorded when creating a pickup for UPS`() {
        val shipmentPickupInfo = createPickup(
            pickupOrder = newPickupOrder(),
            address = ukPickupAddress,
            pickupWindow = pickupTestHelper.pickupWindow(timezone = LONDON_TIMEZONE),
        )

        assertThat(shipmentPickupInfo.vendorPickupId).isEqualTo("2929602E9CP")
        assertThatMetric(PickupCreatedMetric)
            .withLabels(
                PickupCreatedMetric.Labels.PICKUP_COUNTRY withValue ISO3166Alpha3.GBR,
                PickupCreatedMetric.Labels.PICKUP_CARRIER withValue UPS,
                PickupCreatedMetric.Labels.PICKUP_RATE_CURRENCY withValue ProtoCurrencyUnit.GBP,
            )
            .hasCountOf(1)
    }

    @Test
    fun `verify that the 9510114 UPS error code throws an exception`() {
        failNextFranceCreatePickup(
            Error(
                code = "9510114",
                message = "Closing time must be later than or equal to the earliest allowable close time",
            ),
        )

        assertThatThrownBy { createPickup(newPickupOrder()) }
            .isInstanceOf(ShipmentPickupServiceException::class.java)
            .extracting("type")
            .isEqualTo(ShipmentPickupServiceException.ErrorType.LATEST_PICKUP_TIME_TOO_EARLY)
    }

    @Test
    fun `verify that unknown UPS error codes throw an exception`() {
        failNextFranceCreatePickup(Error(code = "9500503", message = "Random error message"))

        assertThatThrownBy { createPickup(newPickupOrder()) }
            .isInstanceOf(ShipmentPickupServiceException::class.java)
            .extracting("type")
            .isEqualTo(ShipmentPickupServiceException.ErrorType.UNKNOWN_PICKUP_REQUEST_ERROR)
    }

    @Test
    fun `does not book the carrier pickup when the pickup address is missing`() {
        val missingAddress = francePickupAddress.copy(token = Token.generate<ADDRESS>().id)

        assertThatThrownBy { createPickup(newPickupOrder(), address = missingAddress) }
            .isBadRequest("Could not find pickup address")
        assertThat(franceUpsApi().lastCreatePickupRequest).isNull()
    }

    @Test
    fun `does not book the carrier pickup when the brand is missing`() {
        val pickupOrder = pickupTestHelper.createPickupOrder(Token.generate<BRAND>())

        assertThatThrownBy { createPickup(pickupOrder) }.isNotFound()
        assertThat(franceUpsApi().lastCreatePickupRequest).isNull()
    }

    @Test
    fun `creates multiple pickups for different pickup time windows with UPS as carrier`() {
        val shipmentPickupInfo1 = createPickup(
            pickupOrder = newPickupOrder(),
            pickupWindow = pickupTestHelper.pickupWindow(timezone = PARIS_TIMEZONE, daysFromNow = 1),
        )
        val shipmentPickupInfo2 = createPickup(
            pickupOrder = newPickupOrder(),
            pickupWindow = pickupTestHelper.pickupWindow(timezone = PARIS_TIMEZONE, daysFromNow = 2),
        )

        pickupTestHelper.assertScheduledPickup(shipmentPickupInfo1) {
            assertThat(scheduledPickupShipments).hasSize(1)
            assertThat(timeZone).isEqualTo(DateTimeZone.forID(PARIS_TIMEZONE))
        }
        pickupTestHelper.assertScheduledPickup(shipmentPickupInfo2) {
            assertThat(scheduledPickupShipments).hasSize(1)
            assertThat(timeZone).isEqualTo(DateTimeZone.forID(PARIS_TIMEZONE))
        }
    }

    @Test
    fun `creates multiple pickups for different pickup locations with UPS as carrier`() {
        val shipmentPickupInfo1 = createPickup(newPickupOrder())
        val shipmentPickupInfo2 = createPickup(
            pickupOrder = newPickupOrder(),
            address = pickupTestHelper.createPickupAddress(FRANCE_ADDRESS_MARSEILLE),
        )

        pickupTestHelper.assertScheduledPickup(shipmentPickupInfo1) {
            assertThat(scheduledPickupShipments).hasSize(1)
            assertThat(timeZone).isEqualTo(DateTimeZone.forID(PARIS_TIMEZONE))
        }
        pickupTestHelper.assertScheduledPickup(shipmentPickupInfo2) {
            assertThat(scheduledPickupShipments).hasSize(1)
            assertThat(timeZone).isEqualTo(DateTimeZone.forID(PARIS_TIMEZONE))
        }
    }

    @Test
    fun `cancels the pickup when it exists and UPS is the carrier`() {
        val pickupOrder = newPickupOrder()
        val shipmentPickupInfo = createPickup(pickupOrder)

        val isCancelled = pickupTestHelper.cancelPickup(pickupOrder, shipmentPickupInfo.scheduledPickupToken!!)

        assertThat(isCancelled).isTrue()
        pickupTestHelper.assertScheduledPickup(shipmentPickupInfo) {
            assertThat(state).isEqualTo(PickupState.CANCELLED)
            assertThat(scheduledPickupShipments).allMatch { it.state == PickupState.CANCELLED }
            assertThat(timeZone).isEqualTo(DateTimeZone.forID(PARIS_TIMEZONE))
        }
    }

    @Test
    fun `shipment metrics are recorded when cancelling a pickup for UPS`() {
        val pickupOrder = newPickupOrder()
        val shipmentPickupInfo = createPickup(
            pickupOrder = pickupOrder,
            address = ukPickupAddress,
            pickupWindow = pickupTestHelper.pickupWindow(timezone = LONDON_TIMEZONE),
        )

        pickupTestHelper.cancelPickup(pickupOrder, shipmentPickupInfo.scheduledPickupToken!!)

        assertThatMetric(PickupCancelledMetric)
            .withLabels(
                PickupCancelledMetric.Labels.PICKUP_COUNTRY withValue ISO3166Alpha3.GBR,
                PickupCancelledMetric.Labels.PICKUP_CARRIER withValue UPS,
            )
            .hasCountOf(1)
    }

    @Test
    fun `cancels the correct pickup when multiple pickups exist for different pickup time windows for UPS`() {
        val pickupOrder1 = newPickupOrder()
        val shipmentPickupInfo1 = createPickup(
            pickupOrder = pickupOrder1,
            pickupWindow = pickupTestHelper.pickupWindow(timezone = PARIS_TIMEZONE, daysFromNow = 1),
        )
        val shipmentPickupInfo2 = createPickup(
            pickupOrder = newPickupOrder(),
            pickupWindow = pickupTestHelper.pickupWindow(timezone = PARIS_TIMEZONE, daysFromNow = 2),
        )

        pickupTestHelper.cancelPickup(pickupOrder1, shipmentPickupInfo1.scheduledPickupToken!!)

        pickupTestHelper.assertScheduledPickup(shipmentPickupInfo1) {
            assertThat(state).isEqualTo(PickupState.CANCELLED)
            assertThat(scheduledPickupShipments.filter { it.state == PickupState.CANCELLED }).hasSize(1)
            assertThat(scheduledPickupShipments).noneMatch { it.state == PickupState.SCHEDULED }
            assertThat(timeZone).isEqualTo(DateTimeZone.forID(PARIS_TIMEZONE))
        }
        pickupTestHelper.assertScheduledPickup(shipmentPickupInfo2) {
            assertThat(state).isEqualTo(PickupState.SCHEDULED)
            assertThat(scheduledPickupShipments.filter { it.state == PickupState.SCHEDULED }).hasSize(1)
            assertThat(scheduledPickupShipments).noneMatch { it.state == PickupState.CANCELLED }
            assertThat(timeZone).isEqualTo(DateTimeZone.forID(PARIS_TIMEZONE))
        }
    }

    @Test
    fun `gets the upcoming pickup for a brand, when it exists for UPS`() {
        val pickupWindow = pickupTestHelper.pickupWindow(timezone = LONDON_TIMEZONE)
        createPickup(
            pickupOrder = newPickupOrder(),
            address = ukPickupAddress,
            pickupWindow = pickupWindow,
            pickupPoint = ShipmentPickupLocation.PickupPoint.FRONT_DOOR,
        )

        val shipmentPickupInfo = getUpcomingPickup(ukPickupAddress)!!

        assertThat(shipmentPickupInfo.pickupCarrier).isEqualTo(UPS)
        pickupTestHelper.assertUpcomingPickupAddress(shipmentPickupInfo, ukPickupAddress)
        assertThat(shipmentPickupInfo.pickupLocation?.pickupPoint).isEqualTo(ShipmentPickupLocation.PickupPoint.FRONT_DOOR)
        pickupTestHelper.assertUpcomingPickupWindow(shipmentPickupInfo, pickupWindow)
    }

    @Test
    fun `gets the upcoming pickup for a brand, when multiple pickups exist at the same location`() {
        val firstPickupWindow = pickupTestHelper.pickupWindow(timezone = PARIS_TIMEZONE, daysFromNow = 1)
        createPickup(newPickupOrder(), pickupWindow = firstPickupWindow)
        createPickup(
            pickupOrder = newPickupOrder(),
            pickupWindow = pickupTestHelper.pickupWindow(timezone = PARIS_TIMEZONE, daysFromNow = 2),
        )

        val shipmentPickupInfo = getUpcomingPickup(francePickupAddress)!!

        assertThat(shipmentPickupInfo.pickupCarrier).isEqualTo(UPS)
        pickupTestHelper.assertUpcomingPickupAddress(shipmentPickupInfo, francePickupAddress)
        pickupTestHelper.assertUpcomingPickupWindow(shipmentPickupInfo, firstPickupWindow)
    }

    @Test
    fun `gets the upcoming pickup for a brand, when multiple pickups exist at multiple pickup locations for UPS`() {
        createPickup(newPickupOrder())
        createPickup(
            pickupOrder = newPickupOrder(),
            address = pickupTestHelper.createPickupAddress(FRANCE_ADDRESS_MARSEILLE),
        )

        val shipmentPickupInfo = getUpcomingPickup(francePickupAddress)!!

        assertThat(shipmentPickupInfo.pickupCarrier).isEqualTo(UPS)
        pickupTestHelper.assertUpcomingPickupAddress(shipmentPickupInfo, francePickupAddress)
    }

    @Test
    fun `createPickup request includes address2 in address line when address2 exists`() {
        createPickup(
            pickupOrder = newPickupOrder(),
            address = ukPickupAddress,
            pickupWindow = pickupTestHelper.pickupWindow(timezone = LONDON_TIMEZONE),
        )

        val shipmentPickupInfo = getUpcomingPickup(ukPickupAddress)!!

        with(shipmentPickupInfo.pickupLocation!!.pickupAddress!!) {
            assertThat(address1).isEqualTo("10 Downing St")
            assertThat(address2).isEqualTo("Westminster")
        }
        assertThat(ukUpsApi().lastCreatePickupRequest?.pickupCreationRequest?.pickupAddress?.addressLine)
            .isEqualTo("10 Downing St Westminster")
    }

    @Test
    fun `throws an error when trying to cancel a pickup that is scheduled for pickup in less than 24 hours`() {
        val pickupOrder = newPickupOrder()
        val shipmentPickupInfo = createPickup(
            pickupOrder = pickupOrder,
            pickupWindow = ShipmentPickupWindow(
                earliestPickupAtTime = clock.currentDateTime().plusHours(2).millis,
                latestPickupAtTime = clock.currentDateTime().plusHours(4).millis,
                timezone = LONDON_TIMEZONE,
            ),
        )

        assertThatThrownBy {
            pickupTestHelper.cancelPickup(pickupOrder, shipmentPickupInfo.scheduledPickupToken!!)
        }.isBadRequest("Cannot cancel a pickup that's scheduled for pickup in less than 24 hours from now")
    }

    @Test
    fun `pickup creation request uses the customer info contact name`() {
        createPickup(newPickupOrder())

        val request = franceUpsApi().lastCreatePickupRequest
        assertThat(request?.pickupCreationRequest?.pickupAddress?.contactName)
            .isEqualTo(ScheduledPickupTestHelper.DEFAULT_PICKUP_CUSTOMER_INFO.contactName)
    }

    @Test
    fun `UPS pickup creation should use stateOrProvince longName for pickup address`() {
        createPickup(newPickupOrder())

        val request = franceUpsApi().lastCreatePickupRequest
        assertThat(request?.pickupCreationRequest?.pickupAddress?.stateProvince).isEqualTo("Île-de-France")
    }

    @Test
    fun `UPS pickup creation should use state for pickup address when ENABLE_LONG_NAME_FOR_STATE_PROVINCE_UPS_PICKUP_ADDRESS setting is disabled`() {
        settingsMutator.writeSingleValue(
            setting = ENABLE_LONG_NAME_FOR_STATE_PROVINCE_UPS_PICKUP_ADDRESS,
            value = false,
        )

        createPickup(newPickupOrder())

        val request = franceUpsApi().lastCreatePickupRequest
        assertThat(request?.pickupCreationRequest?.pickupAddress?.stateProvince).isNull()
    }

    private fun newPickupOrder(): PickupOrder = pickupTestHelper.createPickupOrder(brandToken)

    private fun franceUpsApi(): FakeUpsServiceApi = upsServiceApis[UpsServiceAccount.UPS_FRA] as FakeUpsServiceApi

    private fun ukUpsApi(): FakeUpsServiceApi = upsServiceApis[UpsServiceAccount.UPS_GBR] as FakeUpsServiceApi

    private fun failNextFranceCreatePickup(error: Error) {
        franceUpsApi().failNextCreatePickup(error = error)
    }

    private fun createPickup(
        pickupOrder: PickupOrder,
        address: Address = francePickupAddress,
        pickupWindow: ShipmentPickupWindow = pickupTestHelper.pickupWindow(timezone = PARIS_TIMEZONE),
        pickupPoint: ShipmentPickupLocation.PickupPoint? = null,
        brandCurrency: CurrencyUnit = CurrencyUnit.USD,
    ): ShipmentPickupInfo {
        return pickupTestHelper.createPickup(
            pickupOrder = pickupOrder,
            pickupCarrier = UPS,
            pickupAddress = address,
            pickupWindow = pickupWindow,
            pickupPoint = pickupPoint,
            brandCurrency = brandCurrency,
        )
    }

    private fun getPickupRate(address: Address, brandCurrency: CurrencyUnit): ShipmentPickupRate =
        scheduledPickupService.getPickupRate(
            brandToken = brandToken,
            pickupAddress = address,
            pickupCarrier = UPS,
            pickupCarrierService = null, // service is not required to get pickup rate for UPS
            pickupLocation = ShipmentPickupLocation(pickupAddress = address, isResidence = false),
            pickupWindow = ShipmentPickupWindow(
                earliestPickupAtTime = clock.currentDateTime().plusDays(1).millis,
                latestPickupAtTime = clock.currentDateTime().plusDays(1).plusHours(2).millis,
            ),
            brandCurrency = brandCurrency,
        )

    private fun getUpcomingPickup(address: Address): ShipmentPickupInfo? =
        scheduledPickupService.getUpcomingPickup(
            brandToken = brandToken,
            addressToken = address.token!!.toToken(),
            pickupCarrier = UPS,
            pickupCarrierService = null, // only relevant for FedEx
        )
}
