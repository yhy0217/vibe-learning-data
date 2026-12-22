package com.faire.shipments.pickups

import com.faire.address.AddressFixtures.NETHERLANDS_ADDRESS
import com.faire.address.AddressFixtures.NETHERLANDS_ADDRESS_2
import com.faire.address.AddressFixtures.UK_ADDRESS
import com.faire.common.DateTimes.CENTRAL_EUROPE_TIMEZONE
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.RecordedMetrics
import com.faire.core.time.TestClock
import com.faire.proto.data.Address
import com.faire.proto.dhl.DhlErrorResponse
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.shipping.ScheduledPickupShipment.PickupState
import com.faire.proto.shipping.api.ShipmentPickupCarrier.DHLEXPRESS
import com.faire.proto.shipping.api.ShipmentPickupInfo
import com.faire.proto.shipping.api.ShipmentPickupLocation
import com.faire.proto.shipping.api.ShipmentPickupRate
import com.faire.proto.shipping.api.ShipmentPickupWindow
import com.faire.shipments.metrics.PickupCancelledMetric
import com.faire.shipments.metrics.PickupCreatedMetric
import com.faire.shipments.metrics.PickupRateRequestedMetric
import com.faire.shipments.pickups.ScheduledPickupTestHelper.PickupOrder
import com.faire.shipping.TestShippingAppModule
import com.faire.vendor.dhl.DhlPickupsApiClient.Companion.CANARY_ISLANDS_COUNTRY_CODE
import com.faire.vendor.dhl.api.DhlServiceAccount
import com.faire.vendor.dhl.api.DhlServiceApi
import com.faire.vendor.dhl.api.FakeDhlServiceApi
import com.faire.vendor.ups.ShipmentPickupServiceException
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

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class DhlScheduledPickupServiceTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var scheduledPickupService: ScheduledPickupService

    @Inject
    private lateinit var pickupTestHelper: ScheduledPickupTestHelper

    @Inject
    private lateinit var dhlServiceApis: Map<DhlServiceAccount, @JvmSuppressWildcards DhlServiceApi>

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandToken: Token<BRAND>
    private lateinit var pickupAddress: Address

    @BeforeEach
    fun setUp() {
        RecordedMetrics.clear()
        dhlServiceApis.values.filterIsInstance<FakeDhlServiceApi>().forEach { it.reset() }
        brandToken = pickupTestHelper.createBrand()
        pickupAddress = pickupTestHelper.createPickupAddress(NETHERLANDS_ADDRESS)
    }

    @Test
    fun `get pickup rate with DHL in Netherlands(NLD)`() {
        val pickupRate = getPickupRate(pickupAddress, brandCurrency = CurrencyUnit.EUR)

        assertThat(pickupRate.pickupCost?.amountCents).isEqualTo(0)
        assertThat(pickupRate.pickupCost?.currency).isEqualTo(CurrencyUnit.EUR.toString())
    }

    @Test
    fun `get pickup rate with DHL in Great Britain(GBR)`() {
        val ukPickupAddress = pickupTestHelper.createPickupAddress(UK_ADDRESS)

        val pickupRate = getPickupRate(ukPickupAddress, brandCurrency = CurrencyUnit.GBP)

        assertThat(pickupRate.pickupCost?.amountCents).isEqualTo(0)
    }

    @Test
    fun `creates a new pickup when an existing pickup does not exist with DHL`() {
        val shipmentPickupInfo = createPickup(newPickupOrder())

        assertThat(shipmentPickupInfo.vendorPickupId).isEqualTo("8585376DHL2")
        pickupTestHelper.assertScheduledPickup(shipmentPickupInfo) {
            assertThat(scheduledPickupShipments).hasSize(1)
            assertThat(timeZone).isEqualTo(DateTimeZone.forID(PARIS_TIMEZONE))
        }
    }

    @Test
    fun `creates a new pickup when an existing pickup does not exist with DHL and address is longer than 45 chars`() {
        val longNetherlandsAddress = Address(
            address1 = "Nieuwe Kerkstraat Nieuwe Kerkstraat Nieuwe Kerkstraat Nieuwe Kerkstraat Nieuwe Kerkstraat 84",
            address2 = "Nieuwe Kerkstraat Nieuwe Kerkstraat Nieuwe Kerkstraat",
            city = "Amsterdam",
            postalCode = "1018 EC",
            country = "NLD",
            latitude = 52.3638,
            longitude = 4.90551,
        )
        val longPickupAddress = pickupTestHelper.createPickupAddress(longNetherlandsAddress)

        val shipmentPickupInfo = createPickup(newPickupOrder(), address = longPickupAddress)

        pickupTestHelper.assertScheduledPickup(shipmentPickupInfo) {
            assertThat(scheduledPickupShipments).hasSize(1)
            assertThat(timeZone).isEqualTo(DateTimeZone.forID(PARIS_TIMEZONE))
            assertThat(address.address1).isEqualTo(longNetherlandsAddress.address1)
            assertThat(address.address2).isEqualTo(longNetherlandsAddress.address2)
        }
    }

    @Test
    fun `should send correct country code for Canary Island when creating pickups`() {
        val canaryIslandsAddress = pickupTestHelper.createPickupAddress(
            Address(
                address1 = "11 Calle Suárez Guerra",
                city = "Santa Cruz de Tenerife",
                postalCode = "38003", // Canary Islands: starts with 35 or 38
                country = "ESP",
            ),
        )

        createPickup(
            pickupOrder = newPickupOrder(),
            address = canaryIslandsAddress,
            pickupWindow = pickupTestHelper.pickupWindow(timezone = CENTRAL_EUROPE_TIMEZONE.id),
        )

        val fakeApi = dhlServiceApis[DhlServiceAccount.DHL_ESP] as FakeDhlServiceApi
        assertThat(fakeApi.lastCreatePickupRequest?.customerDetails?.shipperDetails?.postalAddress?.countryCode)
            .isEqualTo(CANARY_ISLANDS_COUNTRY_CODE)
    }

    @Test
    fun `verify that unknown DHL error codes throw an exception`() {
        val fakeApi = dhlServiceApis[DhlServiceAccount.DHL_NLD] as FakeDhlServiceApi
        fakeApi.failNextCreatePickup(
            DhlErrorResponse(
                instance = "/expressapi/pickups",
                detail = "#/customerDetails/shipperDetails/contactInformation/phone: expected minLength: 1, actual: 0",
                title = "Validation error",
                message = "Unprocessable Entity",
                additionalDetails = listOf(),
                status = "422",
            ),
        )

        assertThatThrownBy { createPickup(newPickupOrder()) }
            .isInstanceOf(ShipmentPickupServiceException::class.java)
            .extracting("type")
            .isEqualTo(ShipmentPickupServiceException.ErrorType.UNKNOWN_PICKUP_REQUEST_ERROR)
    }

    @Test
    fun `verify that the 5005 DHL error code throws an exception`() {
        val fakeApi = dhlServiceApis[DhlServiceAccount.DHL_NLD] as FakeDhlServiceApi
        val error = DhlErrorResponse(
            instance = "/expressapi/pickups",
            detail = "5005: The minimum pickup time window overlap for your requested origin is a minimum of '90' " +
                "minutes with a same day pickup initiated latest by '14:30' today. Please note that couriers are " +
                "available for a pickup at the requested origin between '14:30' and '16:30'. " +
                "Times are based on the origin timezone.",
            title = "Validation error",
            message = "Bad request",
            additionalDetails = listOf(),
            status = "400",
        )
        val pickupOrder = newPickupOrder()

        fakeApi.failNextCreatePickup(error)
        assertThatThrownBy { createPickup(pickupOrder) }
            .isInstanceOf(ShipmentPickupServiceException::class.java)
            .extracting("type")
            .isEqualTo(ShipmentPickupServiceException.ErrorType.PICKUP_TIME_NOT_IN_WINDOW)

        fakeApi.failNextCreatePickup(error)
        assertThatThrownBy { createPickup(pickupOrder) }
            .isInstanceOf(ShipmentPickupServiceException::class.java)
            .extracting("localizedMessage")
            .extracting("localizationKey")
            .isEqualTo("shipment_pickups.error.pickup_time_in_window")
    }

    @Test
    fun `should throw when receiving empty responses`() {
        val fakeApi = dhlServiceApis[DhlServiceAccount.DHL_NLD] as FakeDhlServiceApi
        fakeApi.failNextCreatePickupWithEmptyResponse()

        assertThatThrownBy { createPickup(newPickupOrder()) }
            .isInstanceOf(ShipmentPickupServiceException::class.java)
            .extracting("type")
            .isEqualTo(ShipmentPickupServiceException.ErrorType.UNKNOWN_PICKUP_REQUEST_ERROR)
    }

    @Test
    fun `creates separate pickups for DHL orders with the same window`() {
        val pickupWindow = pickupTestHelper.pickupWindow(timezone = PARIS_TIMEZONE)

        val shipmentPickupInfo1 = createPickup(newPickupOrder(), pickupWindow = pickupWindow)
        val shipmentPickupInfo2 = createPickup(newPickupOrder(), pickupWindow = pickupWindow)

        pickupTestHelper.assertScheduledPickup(shipmentPickupInfo1) { assertThat(scheduledPickupShipments).hasSize(1) }
        pickupTestHelper.assertScheduledPickup(shipmentPickupInfo2) { assertThat(scheduledPickupShipments).hasSize(1) }
        assertThat(shipmentPickupInfo1.scheduledPickupToken).isNotEqualTo(shipmentPickupInfo2.scheduledPickupToken)
    }

    @Test
    fun `creates multiple pickups for different pickup time windows with DHL as carrier`() {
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
    fun `creates multiple pickups for different pickup locations with DHL as carrier`() {
        val shipmentPickupInfo1 = createPickup(newPickupOrder())
        val shipmentPickupInfo2 = createPickup(
            pickupOrder = newPickupOrder(),
            address = pickupTestHelper.createPickupAddress(NETHERLANDS_ADDRESS_2),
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
    fun `cancels the pickup when it exists and DHL is the carrier`() {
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
    fun `correctly cancels one of multiple pickups in the same time window for DHL`() {
        val pickupWindow = pickupTestHelper.pickupWindow(timezone = PARIS_TIMEZONE)
        val shipmentPickupInfo1 = createPickup(newPickupOrder(), pickupWindow = pickupWindow)
        val pickupOrder2 = newPickupOrder()
        val shipmentPickupInfo2 = createPickup(pickupOrder2, pickupWindow = pickupWindow)

        pickupTestHelper.cancelPickup(pickupOrder2, shipmentPickupInfo2.scheduledPickupToken!!)

        pickupTestHelper.assertScheduledPickup(shipmentPickupInfo1) { assertThat(state).isEqualTo(PickupState.SCHEDULED) }
        pickupTestHelper.assertScheduledPickup(shipmentPickupInfo2) { assertThat(state).isEqualTo(PickupState.CANCELLED) }
    }

    @Test
    fun `cancels the correct pickup when multiple pickups exist for different pickup time windows for DHL`() {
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
    fun `gets the upcoming pickup for a brand, when it exists for DHL`() {
        val pickupWindow = pickupTestHelper.pickupWindow(timezone = "Europe/London")
        createPickup(
            pickupOrder = newPickupOrder(),
            pickupWindow = pickupWindow,
            pickupPoint = ShipmentPickupLocation.PickupPoint.FRONT_DOOR,
        )

        val shipmentPickupInfo = getUpcomingPickup(pickupAddress)!!

        assertThat(shipmentPickupInfo.pickupCarrier).isEqualTo(DHLEXPRESS)
        pickupTestHelper.assertUpcomingPickupAddress(shipmentPickupInfo, pickupAddress)
        assertThat(shipmentPickupInfo.pickupLocation?.pickupPoint).isEqualTo(ShipmentPickupLocation.PickupPoint.FRONT_DOOR)
        pickupTestHelper.assertUpcomingPickupWindow(shipmentPickupInfo, pickupWindow)
    }

    @Test
    fun `gets the upcoming pickup for a brand, when multiple pickups exist at multiple pickup locations for DHL`() {
        createPickup(newPickupOrder())
        createPickup(
            pickupOrder = newPickupOrder(),
            address = pickupTestHelper.createPickupAddress(NETHERLANDS_ADDRESS_2),
        )

        val shipmentPickupInfo = getUpcomingPickup(pickupAddress)!!

        assertThat(shipmentPickupInfo.pickupCarrier).isEqualTo(DHLEXPRESS)
        pickupTestHelper.assertUpcomingPickupAddress(shipmentPickupInfo, pickupAddress)
    }

    @Test
    fun `shipment metrics are recorded when getting pickup rate for DHL`() {
        getPickupRate(pickupAddress, brandCurrency = CurrencyUnit.EUR)

        assertThatMetric(PickupRateRequestedMetric)
            .withLabels(
                PickupRateRequestedMetric.Labels.PICKUP_COUNTRY withValue ISO3166Alpha3.NLD,
                PickupRateRequestedMetric.Labels.PICKUP_CARRIER withValue DHLEXPRESS,
                PickupRateRequestedMetric.Labels.PICKUP_RATE_CURRENCY withValue ProtoCurrencyUnit.EUR,
            )
            .hasCountOf(1)
    }

    @Test
    fun `shipment metrics are recorded when creating a pickup for DHL`() {
        createPickup(newPickupOrder(), brandCurrency = CurrencyUnit.EUR)

        assertThatMetric(PickupCreatedMetric)
            .withLabels(
                PickupCreatedMetric.Labels.PICKUP_COUNTRY withValue ISO3166Alpha3.NLD,
                PickupCreatedMetric.Labels.PICKUP_CARRIER withValue DHLEXPRESS,
                PickupCreatedMetric.Labels.PICKUP_RATE_CURRENCY withValue ProtoCurrencyUnit.USD,
            )
            .hasCountOf(1)
    }

    @Test
    fun `shipment metrics are recorded when cancelling a pickup for DHL`() {
        val pickupOrder = newPickupOrder()
        val shipmentPickupInfo = createPickup(pickupOrder)

        pickupTestHelper.cancelPickup(pickupOrder, shipmentPickupInfo.scheduledPickupToken!!)

        assertThatMetric(PickupCancelledMetric)
            .withLabels(
                PickupCancelledMetric.Labels.PICKUP_COUNTRY withValue ISO3166Alpha3.NLD,
                PickupCancelledMetric.Labels.PICKUP_CARRIER withValue DHLEXPRESS,
            )
            .hasCountOf(1)
    }

    private fun newPickupOrder(): PickupOrder = pickupTestHelper.createPickupOrder(brandToken)

    private fun createPickup(
        pickupOrder: PickupOrder,
        address: Address = pickupAddress,
        pickupWindow: ShipmentPickupWindow = pickupTestHelper.pickupWindow(timezone = PARIS_TIMEZONE),
        pickupPoint: ShipmentPickupLocation.PickupPoint? = null,
        brandCurrency: CurrencyUnit = CurrencyUnit.USD,
    ): ShipmentPickupInfo {
        return pickupTestHelper.createPickup(
            pickupOrder = pickupOrder,
            pickupCarrier = DHLEXPRESS,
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
            pickupCarrier = DHLEXPRESS,
            pickupCarrierService = null, // service is not required to get pickup rate for DHL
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
            pickupCarrier = DHLEXPRESS,
            pickupCarrierService = null, // only relevant for FedEx
        )
}
