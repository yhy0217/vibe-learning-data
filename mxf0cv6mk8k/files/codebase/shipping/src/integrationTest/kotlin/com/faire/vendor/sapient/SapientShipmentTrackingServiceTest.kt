package com.faire.vendor.sapient

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Shipment
import com.faire.proto.iso3166.ISO3166Alpha3.GBR
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.shipments.ShipmentCarrier.ROYAL_MAIL
import com.faire.shipments.ShipmentCarrier.UPS
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShipmentTrackerQueries
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.proto.GetOrCreateShipmentTrackerRpcRequest.ShipmentTrackingData
import com.faire.vendor.sapient.api.FakeSapientServiceApi
import com.faire.vendor.sapient.shipment_tracking.SapientShipmentTrackingService
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

/**
 * Fake Royalmail tracking code provided by Intersoft Sapient.
 * https://api.intersoftsapient.net/docs/v4/api/index.html#tag/Trackings/paths/~1v4~1trackings/post
 */
private const val FAKE_ROYALMAIL_TRACKING_CODE = "TT000000005GB"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class SapientShipmentTrackingServiceTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var sapientServiceApi: FakeSapientServiceApi

    @Inject
    private lateinit var sapientShipmentTrackingService: SapientShipmentTrackingService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Test
    fun `getOrCreateTracker returns null with invalid tracking code`() {
        val shipmentTrackingData = ShipmentTrackingData(
            carrier = null,
            brandProvidedCarrier = "Royalmail",
            originCountry = GBR,
            shipmentToken = "fake-shipment-token",
            shipmentUpdatedAt = null,
            trackingCode = null,
            vendorShipmentId = null,
            vendorTrackerId = null,
            isShipWithFaire = false,
        )
        var createdTracker = sapientShipmentTrackingService.getOrCreateTracker(shipmentTrackingData)

        assertThat(createdTracker).isNull()

        createdTracker = sapientShipmentTrackingService.getOrCreateTracker(shipmentTrackingData.copy(trackingCode = ""))

        assertThat(createdTracker).isNull()
    }

    @Test
    fun `createTracker returns the correct shipment tracking information`() {
        val createdTracker = sapientShipmentTrackingService.createTracker(
            trackingCode = FAKE_ROYALMAIL_TRACKING_CODE,
            carrier = ROYAL_MAIL,
            shipmentToken = null,
        )

        with(createdTracker!!) {
            assertThat(trackingCode).isEqualTo(FAKE_ROYALMAIL_TRACKING_CODE)
            assertThat(carrier).isEqualTo(ShipmentTrackingCarrier.ROYAL_MAIL)
            assertThat(vendorShipmentId).isNotNull()
        }
    }

    @Test
    fun `createTracker returns null when a tracker was not created successfully`() {
        sapientServiceApi.failNextCreateTrackerRequestWith(listOf())

        val createdTracker = sapientShipmentTrackingService.createTracker(
            trackingCode = FAKE_ROYALMAIL_TRACKING_CODE,
            carrier = ROYAL_MAIL,
            shipmentToken = null,
        )

        assertThat(createdTracker).isNull()
    }

    @Test
    fun `createTracker returns null with an unexpected carrier`() {
        val createdTracker = sapientShipmentTrackingService.createTracker(
            trackingCode = FAKE_ROYALMAIL_TRACKING_CODE,
            carrier = UPS,
            shipmentToken = null,
        )

        assertThat(createdTracker).isNull()
    }

    @Test
    fun `createTracker saves a DbShipmentTracker to the database`() {
        val shipmentToken = createShipment()

        val createdTracker = sapientShipmentTrackingService.createTracker(
            trackingCode = FAKE_ROYALMAIL_TRACKING_CODE,
            carrier = ROYAL_MAIL,
            shipmentToken = shipmentToken.id,
        )!!

        val now = clock.currentDateTime()
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            val dbShipmentTracker = findRoyalMailTracker(session, dbShipment, now)

            assertThat(dbShipmentTracker).isNotNull()
            with(dbShipmentTracker!!) {
                assertThat(trackingCode).isEqualTo(createdTracker.trackingCode)
                assertThat(carrier).isEqualTo(createdTracker.carrier)
                assertThat(vendor).isEqualTo(createdTracker.vendor)
                assertThat(vendorTrackerId).isEqualTo(createdTracker.vendorTrackerId)
                assertThat(vendorShipmentId).isEqualTo(createdTracker.vendorShipmentId)
                assertThat(status).isEqualTo(createdTracker.status)
                assertThat(trackingUrl).isEqualTo(createdTracker.trackingUrl)
                assertThat(shipment).isEqualTo(dbShipment)
            }
        }
    }

    @Test
    fun `createTracker does not create multiple DbShipmentTrackers with the same carrier for a shipment`() {
        val shipmentToken = createShipment()

        sapientShipmentTrackingService.createTracker(
            trackingCode = FAKE_ROYALMAIL_TRACKING_CODE,
            carrier = ROYAL_MAIL,
            shipmentToken = shipmentToken.id,
        )

        val now = clock.currentDateTime()
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(findRoyalMailTracker(session, dbShipment, now)).isNotNull()
        }

        sapientShipmentTrackingService.createTracker(
            trackingCode = FAKE_ROYALMAIL_TRACKING_CODE,
            carrier = ROYAL_MAIL,
            shipmentToken = shipmentToken.id,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            val dbTrackers = ShipmentTrackerQueries.findShipmentTrackers(
                session = session,
                dbShipment = dbShipment,
                carrier = ShipmentTrackingCarrier.ROYAL_MAIL,
                trackingCode = dbShipment.trackingCode,
                now = now,
            )
            assertThat(dbTrackers).hasSize(1)
        }
    }

    @Test
    fun `getValidatedTrackingCode returns formatted alphanumeric tracking code`() {
        val validatedTrackingCode = sapientShipmentTrackingService.getValidatedTrackingCode(
            trackingCode = "TT 00  000_000+5GB",
            carrier = ROYAL_MAIL,
        )

        assertThat(validatedTrackingCode).isEqualTo(FAKE_ROYALMAIL_TRACKING_CODE)
    }

    private fun createShipment(): Token<SHIPMENT> = transactor.callPrimary { session ->
        dbShipmentFactory.create(
            session = session,
            trackingCode = FAKE_ROYALMAIL_TRACKING_CODE,
            provider = ROYAL_MAIL,
            fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
            labelPurchasedBy = Shipment.LabelPurchasedBy.BRAND,
            brandOwnerToken = Token.generate<BRAND>(),
        ).token
    }

    private fun findRoyalMailTracker(
        session: ReadSession,
        dbShipment: DbShippingShipment,
        now: DateTime,
    ): DbShipmentTracker? = ShipmentTrackerQueries.findShipmentTrackers(
        session = session,
        dbShipment = dbShipment,
        carrier = ShipmentTrackingCarrier.ROYAL_MAIL,
        trackingCode = dbShipment.trackingCode,
        now = now,
    ).firstOrNull()
}
