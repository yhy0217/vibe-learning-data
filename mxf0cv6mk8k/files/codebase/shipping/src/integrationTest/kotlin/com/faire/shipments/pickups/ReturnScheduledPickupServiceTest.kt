package com.faire.shipments.pickups

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.ScheduledPickup
import com.faire.proto.easypost.EasyPostAddress
import com.faire.proto.easypost.EasyPostPickup
import com.faire.shipments.ScheduledPickupQueries
import com.faire.shipments.ShipmentCarrier
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.pickups.DbTestPickupSupportedPostalCode
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.LocalTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

// We look two days ahead, so we should start showing dates from the 27th, a Friday.
// The available dates will be Thursday, Friday, Monday - Friday, Monday - Wednesday,
// but we exclude existing pickups or failed pickups.
private val EXPECTED_AVAILABLE_PICKUP_DATES = arrayOf(
    "2018-04-27", // Friday
    "2018-04-30", // Monday
    "2018-05-01", // Tuesday
    "2018-05-02", // Wednesday
    "2018-05-03", // Thursday
    "2018-05-07", // Monday
    "2018-05-08", // Tuesday
    "2018-05-09", // Wednesday
    "2018-05-10", // Thursday
)

private const val SENDER_STREET = "123 Test St"
private const val SHORT_SENDER_STREET2 = "#C"
private const val SENDER_POSTAL_CODE = "94103"
private const val CANADIAN_POSTAL_CODE = "L4J 7G7"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class ReturnScheduledPickupServiceTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var scheduledPickupService: ScheduledPickupService

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var shippingRetailerSeeder: ShippingRetailerSeeder

    @Inject
    private lateinit var dbShippingShipmentFactory: DbShippingShipment.Factory

    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var senderAddressToken: Token<ADDRESS>

    private val easyPostSenderAddress = EasyPostAddress(
        street1 = SENDER_STREET,
        city = "San Francisco",
        state = "CA",
        zip = SENDER_POSTAL_CODE,
        country = "US",
    )

    @BeforeEach
    fun setUp() {
        retailerToken = shippingRetailerSeeder.create()
        senderAddressToken = shippingAddressSeeder.create(address1 = SENDER_STREET, postalCode = SENDER_POSTAL_CODE)
    }

    @Test
    fun `schedules a return pickup through EasyPost`() {
        val earliestLocalPickupAt = clock.currentDateTime().plusDays(2).toFormattedScheduledPickupDate()
        val latestLocalPickupAt = clock.currentDateTime().plusDays(3).toFormattedScheduledPickupDate()

        val scheduledPickup = getOrCreateScheduledPickup(earliestLocalPickupAt, latestLocalPickupAt)

        val boughtPickup = easyPostServiceApi.lastBoughtPickup!!
        assertThat(boughtPickup.status).isEqualTo(EasyPostPickup.Status.scheduled)
        assertThat(boughtPickup.address!!.street1).isEqualTo(SENDER_STREET)
        with(scheduledPickup) {
            assertThat(pickupStatus).isEqualTo(ScheduledPickup.PickupStatus.SCHEDULED)
            assertThat(token).startsWith("sp_")
            assertThat(cutoffPickupAt).isNull()
            assertThat(earliestLocalPickupAt).isEqualTo(boughtPickup.min_datetime)
            assertThat(latestLocalPickupAt).isEqualTo(boughtPickup.max_datetime)
            assertThat(apiResponse).isEqualTo(boughtPickup.toString())
            assertThat(address!!.address1).isEqualTo(SENDER_STREET)
        }
    }

    @Test
    fun `merges a sender street2 shorter than the carrier minimum into street1`() {
        val earliestLocalPickupAt = clock.currentDateTime().plusDays(2).toFormattedScheduledPickupDate()
        val latestLocalPickupAt = clock.currentDateTime().plusDays(3).toFormattedScheduledPickupDate()

        val scheduledPickup = getOrCreateScheduledPickup(
            earliestLocalPickupAt = earliestLocalPickupAt,
            latestLocalPickupAt = latestLocalPickupAt,
            easyPostSenderAddress = easyPostSenderAddress.copy(street2 = SHORT_SENDER_STREET2),
        )

        assertThat(scheduledPickup.pickupStatus).isEqualTo(ScheduledPickup.PickupStatus.SCHEDULED)
        with(easyPostServiceApi.lastBoughtPickup!!.address!!) {
            assertThat(street1).isEqualTo("$SENDER_STREET $SHORT_SENDER_STREET2")
            assertThat(street2).isNull()
        }
    }

    @Test
    fun `records a failed pickup when EasyPost cannot schedule the date, then schedules another date`() {
        clock.setNow(DateTime(2018, 2, 8, 13, 0))
        easyPostServiceApi.addUnavailablePickupDate("2018-02-10")
        val shipmentToken = createReturnShipment()

        val failedPickup = getOrCreateScheduledPickup("2018-02-10 09:00:00", "2018-02-10 17:00:00", shipmentToken)

        assertThat(easyPostServiceApi.lastBoughtPickup).isNull()
        with(failedPickup) {
            assertThat(pickupStatus).isEqualTo(ScheduledPickup.PickupStatus.FAILED)
            assertThat(costCents).isNull()
            assertThat(earliestLocalPickupAt).isEqualTo("2018-02-10 09:00:00")
            assertThat(latestLocalPickupAt).isEqualTo("2018-02-10 17:00:00")
        }

        clock.advance(1, TimeUnit.SECONDS)
        val successfulPickup = getOrCreateScheduledPickup("2018-02-11 09:00:00", "2018-02-11 17:00:00", shipmentToken)

        with(easyPostServiceApi.lastBoughtPickup!!) {
            assertThat(status).isEqualTo(EasyPostPickup.Status.scheduled)
            assertThat(min_datetime).isEqualTo("2018-02-11 09:00:00")
            assertThat(max_datetime).isEqualTo("2018-02-11 17:00:00")
        }
        with(successfulPickup) {
            assertThat(pickupStatus).isEqualTo(ScheduledPickup.PickupStatus.SCHEDULED)
            assertThat(costCents).isEqualTo(1_00L)
            assertThat(earliestLocalPickupAt).isEqualTo("2018-02-11 09:00:00")
            assertThat(latestLocalPickupAt).isEqualTo("2018-02-11 17:00:00")
        }
    }

    @Test
    fun `reuses the existing pickup at the same address and window for another return shipment`() {
        clock.setNow(DateTime(2018, 2, 8, 13, 0))
        val firstShipmentToken = createReturnShipment()
        val successfulPickup = getOrCreateScheduledPickup(
            earliestLocalPickupAt = "2018-02-12 09:00:00",
            latestLocalPickupAt = "2018-02-12 17:00:00",
            shipmentToken = firstShipmentToken,
        )
        val onlyBoughtPickup = easyPostServiceApi.lastBoughtPickup

        val secondShipmentToken = createReturnShipment()
        val reusedPickup = getOrCreateScheduledPickup(
            earliestLocalPickupAt = "2018-02-12 09:00:00",
            latestLocalPickupAt = "2018-02-12 17:00:00",
            shipmentToken = secondShipmentToken,
        )

        assertThat(easyPostServiceApi.lastBoughtPickup).isEqualTo(onlyBoughtPickup)
        with(reusedPickup) {
            assertThat(pickupStatus).isEqualTo(ScheduledPickup.PickupStatus.SCHEDULED)
            assertThat(costCents).isEqualTo(0)
            assertThat(earliestLocalPickupAt).isEqualTo(successfulPickup.earliestLocalPickupAt)
            assertThat(latestLocalPickupAt).isEqualTo(successfulPickup.latestLocalPickupAt)
        }
        transactor.callPrimaryReadOnly { session ->
            with(ScheduledPickupQueries.findByToken(session, successfulPickup.token!!)) {
                assertThat(status).isEqualTo(EasyPostPickup.Status.scheduled)
                assertThat(costCents).isEqualTo(1_00L)
                assertThat(shipmentToken).isEqualTo(firstShipmentToken)
                assertThat(retailerToken).isEqualTo(this@ReturnScheduledPickupServiceTest.retailerToken)
                assertThat(addressToken).isEqualTo(senderAddressToken)
                assertThat(brandToken).isNull()
            }
            with(ScheduledPickupQueries.findByToken(session, reusedPickup.token!!)) {
                assertThat(costCents).isEqualTo(0)
                assertThat(shipmentToken).isEqualTo(secondShipmentToken)
                assertThat(retailerToken).isEqualTo(this@ReturnScheduledPickupServiceTest.retailerToken)
                assertThat(addressToken).isEqualTo(senderAddressToken)
                assertThat(brandToken).isNull()
                assertThat(ownerToken()).isEqualTo(this@ReturnScheduledPickupServiceTest.retailerToken)
            }
        }

        createSupportedPostalCode(SENDER_POSTAL_CODE)
        // Make sure we only list the date once even though there are two upcoming pickups on that day.
        assertThat(getPickupAvailability(SENDER_POSTAL_CODE).upcomingPickupDates).hasSize(1)
    }

    @Test
    fun `does not book the EasyPost pickup when the sender address is missing`() {
        assertThatThrownBy {
            getOrCreateScheduledPickup(
                earliestLocalPickupAt = "2018-02-12 09:00:00",
                latestLocalPickupAt = "2018-02-12 17:00:00",
                senderAddressToken = Token.generate<ADDRESS>(),
            )
        }.isBadRequest("Could not find pickup address")
        assertThat(easyPostServiceApi.lastBoughtPickup).isNull()
    }

    @Test
    fun `does not book the EasyPost pickup when the retailer is missing`() {
        assertThatThrownBy {
            getOrCreateScheduledPickup(
                earliestLocalPickupAt = "2018-02-12 09:00:00",
                latestLocalPickupAt = "2018-02-12 17:00:00",
                retailerToken = Token.generate<RETAILER>(),
            )
        }.isNotFound()
        assertThat(easyPostServiceApi.lastBoughtPickup).isNull()
    }

    @Test
    fun `pickups can be scheduled with earlier latest time to avoid cutoff time errors`() {
        easyPostServiceApi.updateCutoffTime(LocalTime(14, 30))
        // FedEx might return this error
        easyPostServiceApi.failNextBuyPickup("Ready Time after Cutoff Time")
        // ensure that we retry creating a pickup
        easyPostServiceApi.updateCutoffTimeBeforeNextBuyPickup(LocalTime(12, 30))

        val scheduledPickup = getOrCreateScheduledPickup(
            earliestLocalPickupAt = clock.currentDateTime().plusDays(1).plusHours(9).toFormattedScheduledPickupDate(),
            latestLocalPickupAt = clock.currentDateTime().plusDays(1).plusHours(18).toFormattedScheduledPickupDate(),
        )

        with(scheduledPickup) {
            assertThat(pickupStatus).isEqualTo(ScheduledPickup.PickupStatus.SCHEDULED)
            assertThat(address!!.address1).isEqualTo(easyPostServiceApi.lastBoughtPickup!!.address!!.street1)
            assertThat(cutoffPickupAt).isEqualTo(
                clock.currentDateTime().plusDays(1).plusHours(12).toFormattedScheduledPickupDate(),
            )
        }
    }

    @Test
    fun `scheduled pickup will still fail with cutoff time before earliest pickup`() {
        easyPostServiceApi.updateCutoffTime(LocalTime(13, 30))

        val scheduledPickup = getOrCreateScheduledPickup(
            earliestLocalPickupAt = clock.currentDateTime().plusDays(1).plusHours(14).toFormattedScheduledPickupDate(),
            latestLocalPickupAt = clock.currentDateTime().plusDays(1).plusHours(18).toFormattedScheduledPickupDate(),
        )

        with(scheduledPickup) {
            assertThat(pickupStatus).isEqualTo(ScheduledPickup.PickupStatus.FAILED)
            assertThat(address!!.address1).isEqualTo(SENDER_STREET)
            assertThat(cutoffPickupAt).isNull()
        }
    }

    @Test
    fun `get pickup availability`() {
        // The 24th of April, 2018 was a Tuesday
        clock.setNow(DateTime(2018, 4, 24, 13, 0))
        scheduleFailedAndSuccessfulPickups()
        createSupportedPostalCode(SENDER_POSTAL_CODE)

        val pickupAvailability = getPickupAvailability(SENDER_POSTAL_CODE)

        // Make sure the pickup dates are sorted by date, not when they were created.
        assertThat(pickupAvailability.upcomingPickupDates).containsExactly("2018-04-28")
        assertThat(pickupAvailability.availablePickupDates).containsExactly(*EXPECTED_AVAILABLE_PICKUP_DATES)
    }

    @Test
    fun `get pickup availability for Canadian postal codes falls back to the first characters`() {
        clock.setNow(DateTime(2018, 4, 24, 13, 0))
        scheduleFailedAndSuccessfulPickups()

        with(getPickupAvailability(CANADIAN_POSTAL_CODE)) {
            assertThat(isPostalCodeSupported).isFalse()
            assertThat(availablePickupDates).isEmpty()
            assertThat(upcomingPickupDates).isEmpty()
        }

        createSupportedPostalCode(CANADIAN_POSTAL_CODE.take(5))

        val pickupAvailability = getPickupAvailability(CANADIAN_POSTAL_CODE)
        assertThat(pickupAvailability.upcomingPickupDates).containsExactly("2018-04-28")
        assertThat(pickupAvailability.availablePickupDates).containsExactly(*EXPECTED_AVAILABLE_PICKUP_DATES)
    }

    @Test
    fun `get pickup availability for a full Canadian postal code`() {
        clock.setNow(DateTime(2018, 4, 24, 13, 0))
        scheduleFailedAndSuccessfulPickups()
        createSupportedPostalCode(CANADIAN_POSTAL_CODE)

        val pickupAvailability = getPickupAvailability(CANADIAN_POSTAL_CODE)

        assertThat(pickupAvailability.upcomingPickupDates).containsExactly("2018-04-28")
        assertThat(pickupAvailability.availablePickupDates).containsExactly(*EXPECTED_AVAILABLE_PICKUP_DATES)
    }

    private fun scheduleFailedAndSuccessfulPickups() {
        easyPostServiceApi.addUnavailablePickupDate("2018-05-04")
        getOrCreateScheduledPickup("2018-05-04 09:00:00", "2018-05-04 17:00:00")
        getOrCreateScheduledPickup("2018-04-28 09:00:00", "2018-04-28 17:00:00")
    }

    private fun getOrCreateScheduledPickup(
        earliestLocalPickupAt: String,
        latestLocalPickupAt: String,
        shipmentToken: Token<SHIPMENT> = createReturnShipment(),
        easyPostSenderAddress: EasyPostAddress = this.easyPostSenderAddress,
        retailerToken: Token<RETAILER> = this.retailerToken,
        senderAddressToken: Token<ADDRESS> = this.senderAddressToken,
    ): ScheduledPickup {
        return scheduledPickupService.getOrCreateScheduledPickup(
            retailerToken = retailerToken,
            shipmentToken = shipmentToken,
            easyPostSenderAddress = easyPostSenderAddress,
            senderAddressToken = senderAddressToken,
            earliestLocalPickupAt = earliestLocalPickupAt,
            latestLocalPickupAt = latestLocalPickupAt,
            earliestPickupAt = null,
            latestPickupAt = null,
        )
    }

    private fun getPickupAvailability(postalCode: String): ScheduledPickupService.PickupAvailabilityData =
        scheduledPickupService.getPickupAvailability(
            retailerToken = retailerToken,
            carrier = ShipmentCarrier.FEDEX,
            postalCode = postalCode,
        )

    private fun createSupportedPostalCode(postalCode: String) {
        transactor.callPrimary { session ->
            DbTestPickupSupportedPostalCode.create(session, ShipmentCarrier.FEDEX, postalCode)
        }
    }

    private fun createReturnShipment(): Token<SHIPMENT> {
        return transactor.callPrimary { session ->
            dbShippingShipmentFactory.create(
                session = session,
                easyPostShipmentId = "shp_${Token.generate<SHIPMENT>().id}",
            ).token
        }
    }
}
