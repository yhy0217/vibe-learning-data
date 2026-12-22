package com.faire.shipments.pickups

import com.faire.address.AddressFixtures.FRANCE_ADDRESS
import com.faire.address.AddressFixtures.GERMANY_ADDRESS
import com.faire.address.AddressFixtures.JAPAN_ADDRESS
import com.faire.address.AddressFixtures.UK_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.Country
import com.faire.address.abbreviation
import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.common.toCurrencyUnit
import com.faire.common.toDateTime
import com.faire.common.toDateTimeZone
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.time.TestClock
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.StateOrProvince
import com.faire.proto.fedex.FedExErrorResponse
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.shipping.ScheduledPickupShipment.PickupState
import com.faire.proto.shipping.api.Dimensions
import com.faire.proto.shipping.api.GetShipmentPickupScheduleOptionsResponse
import com.faire.proto.shipping.api.Phone
import com.faire.proto.shipping.api.ShipmentPickupCarrier
import com.faire.proto.shipping.api.ShipmentPickupCarrier.FEDEX
import com.faire.proto.shipping.api.ShipmentPickupCustomerInfo
import com.faire.proto.shipping.api.ShipmentPickupInfo
import com.faire.proto.shipping.api.ShipmentPickupItem
import com.faire.proto.shipping.api.ShipmentPickupLocation
import com.faire.proto.shipping.api.ShipmentPickupLocation.PickupPoint
import com.faire.proto.shipping.api.ShipmentPickupRate
import com.faire.proto.shipping.api.ShipmentPickupWindow
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_USA_PICKUPS_FEDEX_GROUND_FLAT_RATE
import com.faire.settings.ShippingShipmentSetting
import com.faire.shipments.metrics.PickupFailedMetric
import com.faire.shipments.pickups.ScheduledPickupTestHelper.PickupOrder
import com.faire.shipping.TestShippingAppModule
import com.faire.vendor.fedex.FedExPickupsApiClient.Companion.CarrierCode
import com.faire.vendor.fedex.FedExPickupsApiClient.Companion.CountryRelationships
import com.faire.vendor.fedex.FedExPickupsApiClient.Companion.PICKUP_TYPE
import com.faire.vendor.fedex.FedExPickupsApiClient.Companion.PackageLocation
import com.faire.vendor.fedex.FedExPickupsApiClient.Companion.WeightUnit
import com.faire.vendor.fedex.api.FakeFedExServiceApi
import com.faire.vendor.fedex.api.FedExServiceAccount
import com.faire.vendor.fedex.api.FedExServiceApi
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.joda.time.LocalDate
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val GROUND_SERVICE = "FEDEX_GROUND"
private const val EXPRESS_SERVICE = "FEDEX_EXPRESS_SAVER"
private const val GROUND_VENDOR_ID = "CPU14541630"
private const val PICKUP_PHONE_NUMBER = "+1 555 987 1234"
private const val SHORT_ADDRESS_2 = "#C"
private const val GERMANY_ACCOUNT_NUMBER = "111111111"
private const val UK_ACCOUNT_NUMBER = "222222222"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class FedExScheduledPickupServiceTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var scheduledPickupService: ScheduledPickupService

    @Inject
    private lateinit var pickupTestHelper: ScheduledPickupTestHelper

    @Inject
    private lateinit var fedExServiceApis: Map<FedExServiceAccount, @JvmSuppressWildcards FedExServiceApi>

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandToken: Token<BRAND>
    private lateinit var pickupAddress: Address
    private lateinit var pickupWindow: ShipmentPickupWindow
    private lateinit var flatRate: FaireMoney

    private val pickupCustomerInfo = ShipmentPickupCustomerInfo(
        companyName = "Fire walk with me",
        contactName = "Dale Cooper",
        phone = Phone(number = PICKUP_PHONE_NUMBER),
    )

    private val pickupItems = listOf(
        ShipmentPickupItem(
            quantity = "1",
            destinationCountryCode = "US",
            weight = "6.0",
            unitOfMeasurement = "imperial",
            dimensions = Dimensions(length = 10f, width = 11f, height = 12f),
        ),
    )

    private fun europeanPickupItems(destinationCountryCode: String): List<ShipmentPickupItem> = listOf(
        ShipmentPickupItem(
            quantity = "1",
            destinationCountryCode = destinationCountryCode,
            weight = "3.0",
            unitOfMeasurement = "metric",
            dimensions = Dimensions(length = 10f, width = 11f, height = 12f),
        ),
    )

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(
            ShippingShipmentSetting.FEDEX_EUROPE_ACCOUNT_NUMBERS_BY_COUNTRY,
            mapOf("DEU" to GERMANY_ACCOUNT_NUMBER, "GBR" to UK_ACCOUNT_NUMBER),
        )
        fedExApi().reset()
        brandToken = pickupTestHelper.createBrand()
        pickupAddress = pickupTestHelper.createPickupAddress(
            USA_ADDRESS.copy(stateOrProvince = StateOrProvince.USA_CA),
        )
        pickupWindow = ShipmentPickupWindow(
            earliestPickupAtTime = clock.currentDateTime().plusHours(2).millis,
            latestPickupAtTime = clock.currentDateTime().plusHours(10).millis,
            timezone = "America/Los_Angeles",
        )
        flatRate = settings.get(brandToken, SHIP_WITH_FAIRE_USA_PICKUPS_FEDEX_GROUND_FLAT_RATE)
    }

    @Test
    fun `should get flat cost for FedEx Ground pickup rate in USA`() {
        val pickupRate = getPickupRate(GROUND_SERVICE)

        assertThat(pickupRate.pickupCost?.amountCents).isEqualTo(flatRate.amountCents)
        assertThat(pickupRate.pickupCost?.currency).isEqualTo(flatRate.currency)
    }

    @Test
    fun `should get zero cost for FedEx Express pickup rate in USA`() {
        val pickupRate = getPickupRate(EXPRESS_SERVICE)

        assertThat(pickupRate.pickupCost?.amountCents).isEqualTo(0)
        assertThat(pickupRate.pickupCost?.currency).isEqualTo(CurrencyUnit.USD.toString())
    }

    @Test
    fun `should create and cancel FedEx Ground pickup in USA`() {
        val pickupOrder = newPickupOrder(GROUND_SERVICE)

        val createResponse = createPickup(pickupOrder)

        assertThat(createResponse.vendorPickupId).isNotNull()
        pickupTestHelper.assertScheduledPickup(createResponse) {
            assertThat(costCents).isEqualTo(flatRate.amountCents)
            assertThat(currency).isEqualTo(flatRate.currency!!.toCurrencyUnit())
            assertThat(earliestPickupAt).isEqualTo(pickupWindow.earliestPickupAtTime!!.toDateTime())
            assertThat(latestPickupAt).isEqualTo(pickupWindow.latestPickupAtTime!!.toDateTime())
            assertThat(timeZone).isEqualTo(pickupWindow.timezone!!.toDateTimeZone())
            assertThat(state).isEqualTo(PickupState.SCHEDULED)
            assertThat(pickupPoint).isEqualTo(PickupPoint.BACK_DOOR)
            assertThat(vendorPickupId).isEqualTo(GROUND_VENDOR_ID)
            assertThat(vendorName).isEqualTo(FEDEX.name)
        }

        val isCancelled = pickupTestHelper.cancelPickup(pickupOrder, createResponse.scheduledPickupToken!!)

        assertThat(isCancelled).isTrue()
        pickupTestHelper.assertScheduledPickup(createResponse) {
            assertThat(state).isEqualTo(PickupState.CANCELLED)
        }
    }

    @Test
    fun `should create and cancel FedEx Express pickup in USA`() {
        val pickupOrder = newPickupOrder(EXPRESS_SERVICE)

        val createResponse = createPickup(pickupOrder)

        assertThat(createResponse.vendorPickupId).isEqualTo("3208|NQAA")
        assertThat(pickupTestHelper.cancelPickup(pickupOrder, createResponse.scheduledPickupToken!!)).isTrue()
    }

    @Test
    fun `should throw exception when create pickup returns an error`() {
        val errorMessage = "Error message from FedEx"
        fedExApi().failNextCreatePickup(error = FedExErrorResponse.Error(message = errorMessage))

        assertThatThrownBy { createPickup(newPickupOrder(EXPRESS_SERVICE)) }.isBadRequest(errorMessage)
        assertPickupFailedMetric(PickupFailedMetric.Operation.CREATE)
    }

    @Test
    fun `should throw exception when cancel pickup returns an error`() {
        val pickupOrder = newPickupOrder(EXPRESS_SERVICE)
        val createResponse = createPickup(pickupOrder)
        val errorMessage = "Error message from FedEx"
        fedExApi().failNextCancelPickup(error = FedExErrorResponse.Error(message = errorMessage))

        assertThatThrownBy {
            pickupTestHelper.cancelPickup(pickupOrder, createResponse.scheduledPickupToken!!)
        }.isBadRequest(errorMessage)
        assertPickupFailedMetric(PickupFailedMetric.Operation.CANCEL)
    }

    @Test
    fun `should send proper create and cancel pickup requests to FedEx API`() {
        val pickupOrder = newPickupOrder(EXPRESS_SERVICE)
        val fakeApi = fedExApi()

        val createResponse = createPickup(pickupOrder)

        val createPickupRequest = fakeApi.lastCreatePickupRequest!!
        assertThat(createPickupRequest.associatedAccountNumber).isNotNull()
        with(createPickupRequest.originDetail?.pickupLocation?.address!!) {
            assertThat(streetLines).containsOnly(USA_ADDRESS.address1)
            assertThat(city).isEqualTo(USA_ADDRESS.city)
            assertThat(stateOrProvinceCode).isEqualTo(StateOrProvince.USA_CA.abbreviation)
            assertThat(postalCode).isEqualTo(USA_ADDRESS.postalCode)
            assertThat(countryCode).isEqualTo(Country.USA.iso3166alpha2.name)
        }
        with(createPickupRequest.originDetail?.pickupLocation?.contact!!) {
            assertThat(companyName).isEqualTo(pickupCustomerInfo.companyName)
            assertThat(personName).isEqualTo(pickupCustomerInfo.contactName)
            assertThat(phoneNumber).isEqualTo("15559871234")
            assertThat(phoneExtension).isNull()
        }
        with(createPickupRequest) {
            assertThat(originDetail?.packageLocation).isEqualTo(PackageLocation.REAR.name)
            assertThat(totalWeight?.units).isEqualTo(WeightUnit.LB.name)
            assertThat(totalWeight?.value_).isEqualTo(6.0)
            assertThat(packageCount).isEqualTo(1)
            assertThat(carrierCode).isEqualTo(CarrierCode.FDXE.name)
            assertThat(pickupType).isEqualTo(PICKUP_TYPE)
        }

        pickupTestHelper.cancelPickup(pickupOrder, createResponse.scheduledPickupToken!!)

        val timeZone = pickupWindow.timezone!!.toDateTimeZone()
        val scheduleDate = pickupWindow.earliestPickupAtTime!!.toDateTime().withZone(timeZone).toString("YYYY-MM-dd")
        with(fakeApi.lastCancelPickupRequest!!) {
            assertThat(scheduledDate).isEqualTo(scheduleDate)
            assertThat(pickupConfirmationCode).isNotNull()
            assertThat(location).isNotNull()
        }
    }

    @Test
    fun `should merge an address2 shorter than the carrier minimum into a single street line`() {
        val pickupAddressWithShortAddress2 = pickupTestHelper.createPickupAddress(
            USA_ADDRESS.copy(stateOrProvince = StateOrProvince.USA_CA, address2 = SHORT_ADDRESS_2),
        )

        createPickup(newPickupOrder(EXPRESS_SERVICE), pickupAddressWithShortAddress2)

        with(fedExApi().lastCreatePickupRequest!!.originDetail!!.pickupLocation!!.address!!) {
            assertThat(streetLines).containsExactly("${USA_ADDRESS.address1} $SHORT_ADDRESS_2")
        }
    }

    @Test
    fun `should not bundle FedEx Ground with FedEx Express`() {
        val groundCreateResponse = createPickup(newPickupOrder(GROUND_SERVICE))
        val expressCreateResponse = createPickup(newPickupOrder(EXPRESS_SERVICE))

        assertThat(expressCreateResponse.scheduledPickupToken).isNotEqualTo(groundCreateResponse.scheduledPickupToken)
    }

    @Test
    fun `should return upcoming FedEx Ground pickup`() {
        createPickup(newPickupOrder(GROUND_SERVICE))

        assertThat(getUpcomingPickup(GROUND_SERVICE)).isNotNull()
        assertThat(getUpcomingPickup(EXPRESS_SERVICE)).isNull()
    }

    @Test
    fun `should return upcoming FedEx Express pickup`() {
        createPickup(newPickupOrder(EXPRESS_SERVICE))

        assertThat(getUpcomingPickup(GROUND_SERVICE)).isNull()
        assertThat(getUpcomingPickup(EXPRESS_SERVICE)).isNotNull()
    }

    @Test
    fun `should match the upcoming FedEx pickup with the same service among several candidates`() {
        val groundPickupToken = createPickup(newPickupOrder(GROUND_SERVICE)).scheduledPickupToken
        val expressPickupToken = createPickup(newPickupOrder(EXPRESS_SERVICE)).scheduledPickupToken

        assertThat(getUpcomingPickup(GROUND_SERVICE)?.scheduledPickupToken).isEqualTo(groundPickupToken)
        assertThat(getUpcomingPickup(EXPRESS_SERVICE)?.scheduledPickupToken).isEqualTo(expressPickupToken)
    }

    @Test
    fun `should create and cancel a domestic FedEx pickup in Europe with the country account number`() {
        val europeApi = fedExApi(FedExServiceAccount.FEDEX_EUROPE)
        europeApi.reset()
        val germanPickupAddress = pickupTestHelper.createPickupAddress(GERMANY_ADDRESS)
        val germanPickupWindow = pickupWindow.copy(timezone = "Europe/Berlin")
        val pickupOrder = newPickupOrder(EXPRESS_SERVICE)

        val createResponse = createPickup(
            pickupOrder = pickupOrder,
            pickupAddress = germanPickupAddress,
            pickupWindow = germanPickupWindow,
            pickupItems = europeanPickupItems(destinationCountryCode = "DE"),
        )

        assertThat(createResponse.vendorPickupId).isEqualTo("3208|NQAA")
        with(europeApi.lastCreatePickupRequest!!) {
            assertThat(associatedAccountNumber?.value_).isEqualTo(GERMANY_ACCOUNT_NUMBER)
            assertThat(originDetail?.pickupLocation?.address?.countryCode).isEqualTo(Country.DEU.iso3166alpha2.name)
            assertThat(originDetail?.pickupLocation?.address?.stateOrProvinceCode).isEmpty()
            assertThat(totalWeight?.units).isEqualTo(WeightUnit.KG.name)
            assertThat(carrierCode).isEqualTo(CarrierCode.FDXE.name)
            assertThat(countryRelationships).isEqualTo(CountryRelationships.DOMESTIC.name)
        }
        assertThat(fedExApi().lastCreatePickupRequest).isNull()

        assertThat(pickupTestHelper.cancelPickup(pickupOrder, createResponse.scheduledPickupToken!!)).isTrue()
        assertThat(europeApi.lastCancelPickupRequest?.associatedAccountNumber?.value_).isEqualTo(GERMANY_ACCOUNT_NUMBER)
        assertThat(fedExApi().lastCancelPickupRequest).isNull()
    }

    @Test
    fun `should create an international FedEx pickup in the UK with the UK account number`() {
        val europeApi = fedExApi(FedExServiceAccount.FEDEX_EUROPE)
        europeApi.reset()
        val ukPickupAddress = pickupTestHelper.createPickupAddress(UK_ADDRESS)

        createPickup(
            pickupOrder = newPickupOrder(EXPRESS_SERVICE),
            pickupAddress = ukPickupAddress,
            pickupWindow = pickupWindow.copy(timezone = "Europe/London"),
            pickupItems = europeanPickupItems(destinationCountryCode = "FR"),
        )

        with(europeApi.lastCreatePickupRequest!!) {
            assertThat(associatedAccountNumber?.value_).isEqualTo(UK_ACCOUNT_NUMBER)
            assertThat(originDetail?.pickupLocation?.address?.countryCode).isEqualTo(Country.GBR.iso3166alpha2.name)
            assertThat(countryRelationships).isEqualTo(CountryRelationships.INTERNATIONAL.name)
        }
    }

    @Test
    fun `should not set country relationships for pickups outside of Europe`() {
        createPickup(newPickupOrder(EXPRESS_SERVICE))

        assertThat(fedExApi().lastCreatePickupRequest!!.countryRelationships).isNull()
    }

    @Test
    fun `should get zero cost for FedEx pickup rate outside of the USA`() {
        val ukPickupAddress = pickupTestHelper.createPickupAddress(UK_ADDRESS)

        val pickupRate = scheduledPickupService.getPickupRate(
            brandToken = brandToken,
            pickupAddress = ukPickupAddress,
            pickupCarrier = FEDEX,
            pickupCarrierService = GROUND_SERVICE,
            pickupLocation = ShipmentPickupLocation(pickupAddress = ukPickupAddress, pickupPoint = PickupPoint.BACK_DOOR),
            pickupWindow = pickupWindow,
            brandCurrency = CurrencyUnit.USD,
        )

        assertThat(pickupRate.pickupCost?.amountCents).isEqualTo(0)
    }

    private fun assertPickupFailedMetric(operation: PickupFailedMetric.Operation) {
        assertThatMetric(PickupFailedMetric)
            .withLabels(
                PickupFailedMetric.Labels.PICKUP_COUNTRY withValue ISO3166Alpha3.USA,
                PickupFailedMetric.Labels.PICKUP_CARRIER withValue FEDEX,
                PickupFailedMetric.Labels.OPERATION withValue operation,
            )
            .hasCountOf(1)
    }

    @Test
    fun `should return FedEx pickup schedule options for the requested USA dates`() {
        val response = getPickupScheduleOptions(dispatchDates = listOf("2026-12-07", "2026-12-08"))

        assertThat(response.isSupported).isTrue()
        assertThat(response.pickupTimezone).isEqualTo("America/Los_Angeles")
        assertThat(response.options.map { it.pickupDate }).containsExactly("2026-12-07", "2026-12-08")
        with(response.options.first()) {
            assertThat(earliestReadyTime).isEqualTo("09:00")
            assertThat(cutoffTime).isEqualTo("14:00")
            assertThat(accessTimeMinutes).isEqualTo(240)
        }
        with(fedExApi().pickupAvailabilityRequests.first()) {
            assertThat(carriers).containsExactly(CarrierCode.FDXE.name)
            assertThat(countryRelationship).isEqualTo(CountryRelationships.DOMESTIC.name)
            assertThat(pickupAddress?.countryCode).isEqualTo(Country.USA.iso3166alpha2.name)
            assertThat(associatedAccountNumber).isNotNull()
        }
    }

    @Test
    fun `should check the next two weekdays for FedEx Express and ten for FedEx Ground by default`() {
        val expressDates = getPickupScheduleOptions(pickupCarrierService = EXPRESS_SERVICE).options.map { it.pickupDate }
        val groundDates = getPickupScheduleOptions(pickupCarrierService = GROUND_SERVICE).options.map { it.pickupDate }

        assertThat(expressDates).hasSize(2)
        assertThat(groundDates).hasSize(10)
        assertThat((expressDates + groundDates).map { LocalDate.parse(it).dayOfWeek }).allMatch { it <= 5 }
        assertThat(fedExApi().pickupAvailabilityRequests.mapToSet { it.carriers.single() })
            .containsExactlyInAnyOrder(CarrierCode.FDXE.name, CarrierCode.FDXG.name)
    }

    @Test
    fun `should leave out the dates FedEx has no pickup options for`() {
        fedExApi().markPickupDateUnavailable("2026-12-08")

        val response = getPickupScheduleOptions(dispatchDates = listOf("2026-12-07", "2026-12-08"))

        assertThat(response.options.map { it.pickupDate }).containsExactly("2026-12-07")
    }

    @Test
    fun `should report schedule options as unsupported when FedEx returns no options`() {
        fedExApi().failNextPickupAvailability(error = FedExErrorResponse.Error(message = "Error message from FedEx"))

        val response = getPickupScheduleOptions(dispatchDates = listOf("2026-12-07"))

        assertThat(response.isSupported).isFalse()
        assertThat(response.options).isEmpty()
    }

    @Test
    fun `should check international FedEx pickup schedule options in Europe with the country account number`() {
        val europeApi = fedExApi(FedExServiceAccount.FEDEX_EUROPE)
        europeApi.reset()
        val germanPickupAddress = pickupTestHelper.createPickupAddress(GERMANY_ADDRESS)

        val response = scheduledPickupService.getPickupScheduleOptions(
            pickupAddress = germanPickupAddress,
            pickupCarrier = FEDEX,
            pickupCarrierService = EXPRESS_SERVICE,
            destinationCountryCode = "FR",
            dispatchDates = listOf("2026-12-07"),
        )

        assertThat(response.isSupported).isTrue()
        assertThat(response.pickupTimezone).isEqualTo("Europe/Berlin")
        with(europeApi.pickupAvailabilityRequests.single()) {
            assertThat(associatedAccountNumber).isEqualTo(GERMANY_ACCOUNT_NUMBER)
            assertThat(pickupAddress?.countryCode).isEqualTo(Country.DEU.iso3166alpha2.name)
            assertThat(pickupAddress?.stateOrProvinceCode).isEmpty()
            assertThat(countryRelationship).isEqualTo(CountryRelationships.INTERNATIONAL.name)
        }
        assertThat(fedExApi().pickupAvailabilityRequests).isEmpty()
    }

    @Test
    fun `should report schedule options as unsupported for a European country without an account number`() {
        val frenchPickupAddress = pickupTestHelper.createPickupAddress(FRANCE_ADDRESS)

        val response = scheduledPickupService.getPickupScheduleOptions(
            pickupAddress = frenchPickupAddress,
            pickupCarrier = FEDEX,
            pickupCarrierService = EXPRESS_SERVICE,
            destinationCountryCode = "FR",
            dispatchDates = listOf("2026-12-07"),
        )

        assertThat(response.isSupported).isFalse()
        assertThat(fedExApi(FedExServiceAccount.FEDEX_EUROPE).pickupAvailabilityRequests).isEmpty()
    }

    @Test
    fun `should report schedule options as unsupported for a country FedEx does not pick up in`() {
        val japanPickupAddress = pickupTestHelper.createPickupAddress(JAPAN_ADDRESS)

        val response = scheduledPickupService.getPickupScheduleOptions(
            pickupAddress = japanPickupAddress,
            pickupCarrier = FEDEX,
            pickupCarrierService = EXPRESS_SERVICE,
            destinationCountryCode = "JP",
            dispatchDates = listOf("2026-12-07"),
        )

        assertThat(response.isSupported).isFalse()
    }

    @Test
    fun `should report schedule options as unsupported for carriers without availability support`() {
        val response = scheduledPickupService.getPickupScheduleOptions(
            pickupAddress = pickupAddress,
            pickupCarrier = ShipmentPickupCarrier.UPS,
            pickupCarrierService = null,
            destinationCountryCode = "US",
            dispatchDates = listOf("2026-12-07"),
        )

        assertThat(response.isSupported).isFalse()
    }

    private fun getPickupScheduleOptions(
        pickupCarrierService: String = EXPRESS_SERVICE,
        dispatchDates: List<String> = listOf(),
    ): GetShipmentPickupScheduleOptionsResponse = scheduledPickupService.getPickupScheduleOptions(
        pickupAddress = pickupAddress,
        pickupCarrier = FEDEX,
        pickupCarrierService = pickupCarrierService,
        destinationCountryCode = "US",
        dispatchDates = dispatchDates,
    )

    private fun fedExApi(
        serviceAccount: FedExServiceAccount = FedExServiceAccount.FEDEX_USA,
    ): FakeFedExServiceApi = fedExServiceApis[serviceAccount] as FakeFedExServiceApi

    private fun newPickupOrder(shipmentService: String): PickupOrder =
        pickupTestHelper.createPickupOrder(brandToken, shipmentService = shipmentService)

    private fun createPickup(
        pickupOrder: PickupOrder,
        pickupAddress: Address = this.pickupAddress,
        pickupWindow: ShipmentPickupWindow = this.pickupWindow,
        pickupItems: List<ShipmentPickupItem> = this.pickupItems,
    ): ShipmentPickupInfo {
        return pickupTestHelper.createPickup(
            pickupOrder = pickupOrder,
            pickupCarrier = FEDEX,
            pickupAddress = pickupAddress,
            pickupWindow = pickupWindow,
            pickupPoint = PickupPoint.BACK_DOOR,
            pickupItems = pickupItems,
            pickupCustomerInfo = pickupCustomerInfo,
        )
    }

    private fun getPickupRate(pickupCarrierService: String): ShipmentPickupRate =
        scheduledPickupService.getPickupRate(
            brandToken = brandToken,
            pickupAddress = pickupAddress,
            pickupCarrier = FEDEX,
            pickupCarrierService = pickupCarrierService,
            pickupLocation = ShipmentPickupLocation(
                pickupAddress = pickupAddress,
                isResidence = false,
                pickupPoint = PickupPoint.BACK_DOOR,
            ),
            pickupWindow = pickupWindow,
            brandCurrency = CurrencyUnit.USD,
        )

    private fun getUpcomingPickup(pickupCarrierService: String): ShipmentPickupInfo? =
        scheduledPickupService.getUpcomingPickup(
            brandToken = brandToken,
            addressToken = pickupAddress.token!!.toToken(),
            pickupCarrier = FEDEX,
            pickupCarrierService = pickupCarrierService,
        )
}
