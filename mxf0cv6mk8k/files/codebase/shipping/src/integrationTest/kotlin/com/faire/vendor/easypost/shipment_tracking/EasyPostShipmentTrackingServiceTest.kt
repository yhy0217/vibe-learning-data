package com.faire.vendor.easypost.shipment_tracking

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Shipment
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor.EASY_POST
import com.faire.settings.SettingsMutator
import com.faire.shipments.CoreShipmentSetting
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentCarrier.DPDUK
import com.faire.shipments.ShipmentCarrier.INTERLINK_EXPRESS
import com.faire.shipments.ShipmentCarrier.UPS
import com.faire.shipments.toShipmentTrackingCarrier
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShipmentTrackerQueries
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.proto.GetOrCreateShipmentTrackerRpcRequest.ShipmentTrackingData
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val EXAMPLE_TRACKING_CODE = "123456"
private const val EXAMPLE_EASYPOST_SHIPMENT_ID = "shp_123456789"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostShipmentTrackingServiceTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var easyPostShipmentTrackingService: EasyPostShipmentTrackingService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Test
    fun `getTracker returns the correct shipment tracking information`() {
        // Create tracker first
        val createdTracker = easyPostShipmentTrackingService.createTracker(
            trackingCode = EXAMPLE_TRACKING_CODE,
            carrier = UPS,
            shipmentToken = null,
        )

        // Get tracker by ID
        val vendorTrackerId = createdTracker?.vendorTrackerId!!
        val tracker = easyPostShipmentTrackingService.getTracker(UPS.toShipmentTrackingCarrier(), vendorTrackerId)
        with(tracker!!) {
            assertThat(this.carrier).isEqualTo(ShipmentTrackingCarrier.UPS)
            assertThat(this.status).isEqualTo(Shipment.TrackingStatus.IN_TRANSIT)
            assertThat(this.trackingCode).isEqualTo(trackingCode)
            assertThat(this.vendor).isEqualTo(EASY_POST)
            assertThat(this.vendorTrackerId).isEqualTo(vendorTrackerId)
        }
    }

    @Test
    fun `getTracker returns null when a tracker does not exist with the given tracking number`() {
        easyPostServiceApi.failNextGetTrackerRequest(message = "Tracker does not exist")

        val tracker = easyPostShipmentTrackingService.getTracker(UPS.toShipmentTrackingCarrier(), "trk_123456")
        assertThat(tracker).isNull()
    }

    @Test
    fun `Aramex tracking URL skips new tracker creation only while detection is disabled`() {
        val trackingData = ShipmentTrackingData(
            brandProvidedCarrier = "https://www.aramex.com/us/en/track/results?ShipmentNumber=38281847380",
            trackingCode = FakeEasyPostServiceApi.FAKE_TRACKING_CODE_IN_TRANSIT,
        )
        settingsMutator.writeSingleValue(CoreShipmentSetting.CARRIERS_TO_SKIP_TRACKER_DETECTION_FOR, setOf("Aramex"))

        assertThat(easyPostShipmentTrackingService.getOrCreateTracker(trackingData)).isNull()

        settingsMutator.writeSingleValue(CoreShipmentSetting.CARRIERS_TO_SKIP_TRACKER_DETECTION_FOR, setOf())

        assertThat(easyPostShipmentTrackingService.getOrCreateTracker(trackingData)).isNotNull()
    }

    @Test
    fun `createTracker returns the correct shipment tracking information`() {
        val createdTracker = easyPostShipmentTrackingService.createTracker(
            trackingCode = EXAMPLE_TRACKING_CODE,
            carrier = UPS,
            shipmentToken = null,
        )
        with(createdTracker!!) {
            assertThat(this.carrier).isEqualTo(ShipmentTrackingCarrier.UPS)
            assertThat(this.status).isEqualTo(Shipment.TrackingStatus.IN_TRANSIT)
            assertThat(this.trackingCode).isEqualTo(trackingCode)
            assertThat(this.vendor).isEqualTo(EASY_POST)
        }
    }

    @Test
    fun `createTracker does not fallback to incompatible brand supplied carriers`() {
        easyPostServiceApi.failNextCreateTrackerRequest(message = "Invalid input")
        settingsMutator.writeSingleValue(
            CoreShipmentSetting.CARRIERS_TO_SKIP_TRACKER_DETECTION_FOR,
            setOf("EXLA"),
        )

        val shipmentTrackingData = ShipmentTrackingData(
            carrier = null,
            brandProvidedCarrier = "EXLA",
            originCountry = ISO3166Alpha3.GBR,
            shipmentToken = null,
            shipmentUpdatedAt = null,
            trackingCode = FakeEasyPostServiceApi.FAKE_TRACKING_CODE_IN_TRANSIT,
            vendorShipmentId = null,
            vendorTrackerId = null,
            isShipWithFaire = false,
        )

        assertThat(easyPostShipmentTrackingService.getOrCreateTracker(shipmentTrackingData)).isNull()
    }

    @Test
    fun `getOrCreateTracker skips tracker detection case-insensitively for brand supplied carriers`() {
        settingsMutator.writeSingleValue(
            CoreShipmentSetting.CARRIERS_TO_SKIP_TRACKER_DETECTION_FOR,
            setOf("Yanwen"),
        )

        // brandProvidedCarrier casing differs from the configured value; matching must still skip detection. With a valid
        // tracking code and no skip, getOrCreateTracker would create and return a tracker, so a null result proves the
        // case-insensitive skip fired.
        val shipmentTrackingData = ShipmentTrackingData(
            carrier = null,
            brandProvidedCarrier = "yanwen",
            originCountry = ISO3166Alpha3.GBR,
            shipmentToken = null,
            shipmentUpdatedAt = null,
            trackingCode = FakeEasyPostServiceApi.FAKE_TRACKING_CODE_IN_TRANSIT,
            vendorShipmentId = null,
            vendorTrackerId = null,
            isShipWithFaire = false,
        )

        assertThat(easyPostShipmentTrackingService.getOrCreateTracker(shipmentTrackingData)).isNull()
    }

    @Test
    fun `createTracker returns null when a tracker was not created successfully`() {
        easyPostServiceApi.failNextCreateTrackerRequest(message = "Invalid input")

        val tracker = easyPostShipmentTrackingService.createTracker(
            trackingCode = "unknown",
            carrier = UPS,
            shipmentToken = null,
        )
        assertThat(tracker).isNull()
    }

    @Test
    fun `createTracker saves a DbShipmentTracker to the database`() {
        val shipmentToken = createShipment()

        val createdTracker = easyPostShipmentTrackingService.createTracker(
            trackingCode = EXAMPLE_TRACKING_CODE,
            carrier = UPS,
            shipmentToken = shipmentToken.id,
        )!!

        val now = clock.currentDateTime()
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            val dbShipmentTracker = findTracker(session, dbShipment, ShipmentTrackingCarrier.UPS, now)

            assertTrackerMatches(session, createdTracker, dbShipmentTracker, dbShipment)
        }
    }

    @Test
    fun `createTracker can create multiple DbShipmentTrackers with different carriers for a shipment`() {
        val shipmentToken = createShipment()

        val dpdUkTracker = easyPostShipmentTrackingService.createTracker(
            trackingCode = EXAMPLE_TRACKING_CODE,
            carrier = DPDUK,
            shipmentToken = shipmentToken.id,
        )!!
        val interlinkExpressTracker = easyPostShipmentTrackingService.createTracker(
            trackingCode = EXAMPLE_TRACKING_CODE,
            carrier = INTERLINK_EXPRESS,
            shipmentToken = shipmentToken.id,
        )!!

        val now = clock.currentDateTime()
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)

            assertTrackerMatches(
                session = session,
                shipmentTracker = dpdUkTracker,
                dbShipmentTracker = findTracker(session, dbShipment, dpdUkTracker.carrier!!, now),
                dbShipment = dbShipment,
            )
            assertTrackerMatches(
                session = session,
                shipmentTracker = interlinkExpressTracker,
                dbShipmentTracker = findTracker(session, dbShipment, interlinkExpressTracker.carrier!!, now),
                dbShipment = dbShipment,
            )
        }
    }

    @Test
    fun `createTracker does not create multiple DbShipmentTrackers with the same carrier for a shipment`() {
        val shipmentToken = createShipment()

        repeat(2) {
            easyPostShipmentTrackingService.createTracker(
                trackingCode = EXAMPLE_TRACKING_CODE,
                carrier = UPS,
                shipmentToken = shipmentToken.id,
            )
        }

        val now = clock.currentDateTime()
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            val dbTrackers = ShipmentTrackerQueries.findShipmentTrackers(
                session = session,
                dbShipment = dbShipment,
                carrier = ShipmentTrackingCarrier.UPS,
                trackingCode = dbShipment.trackingCode,
                now = now,
            )
            assertThat(dbTrackers).hasSize(1)
        }
    }

    @Test
    fun `getOrCreateTracker retries with INTERLINK_EXPRESS when initial DPD attempt fails`() {
        val shipmentToken = createShipment(trackingCode = FakeEasyPostServiceApi.FAKE_TRACKING_CODE_IN_TRANSIT)
        easyPostServiceApi.fakeNextCreateTrackerStatus(EasyPostTracker.Status.unknown)

        val shipmentTracker = easyPostShipmentTrackingService.getOrCreateTracker(
            ShipmentTrackingData(
                carrier = "DPD",
                brandProvidedCarrier = null,
                originCountry = null,
                shipmentToken = shipmentToken.id,
                shipmentUpdatedAt = null,
                trackingCode = FakeEasyPostServiceApi.FAKE_TRACKING_CODE_IN_TRANSIT,
                vendorShipmentId = null,
                vendorTrackerId = null,
                isShipWithFaire = false,
            ),
        )

        with(shipmentTracker!!) {
            assertThat(trackingCode).isEqualTo(FakeEasyPostServiceApi.FAKE_TRACKING_CODE_IN_TRANSIT)
            assertThat(carrier).isEqualTo(ShipmentTrackingCarrier.INTERLINK_EXPRESS)
        }
    }

    @Test
    fun `getOrCreateTracker does not retry other carriers for ship-with-Faire shipments`() {
        assertNoCarrierRetryOnFailure(isShipWithFaire = true)
    }

    @Test
    fun `getOrCreateTracker does not retry other carriers for brand-provided shipments`() {
        assertNoCarrierRetryOnFailure(isShipWithFaire = false)
    }

    /**
     * A failed tracker creation must not walk the shipment onto a different carrier: the shipment's
     * provider stays exactly as it was created.
     */
    private fun assertNoCarrierRetryOnFailure(isShipWithFaire: Boolean) {
        val shipmentToken = createShipment(trackingCode = FakeEasyPostServiceApi.FAKE_UPS_TRACKING_CODE)
        easyPostServiceApi.failNextCreateTrackerRequest(message = "error")

        val shipmentTracker = easyPostShipmentTrackingService.getOrCreateTracker(
            ShipmentTrackingData(
                carrier = UPS.easyPostName,
                brandProvidedCarrier = null,
                originCountry = null,
                shipmentToken = shipmentToken.id,
                shipmentUpdatedAt = null,
                trackingCode = FakeEasyPostServiceApi.FAKE_UPS_TRACKING_CODE,
                vendorShipmentId = null,
                vendorTrackerId = null,
                isShipWithFaire = isShipWithFaire,
            ),
        )

        assertThat(shipmentTracker).isNull()
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.provider).isEqualTo(ShipmentCarrier.fromEasyPostString(UPS.easyPostName))
        }
    }

    private fun createShipment(trackingCode: String = EXAMPLE_TRACKING_CODE): Token<SHIPMENT> =
        transactor.callPrimary { session ->
            dbShipmentFactory.create(
                session = session,
                trackingCode = trackingCode,
                provider = UPS,
                easyPostShipmentId = EXAMPLE_EASYPOST_SHIPMENT_ID,
                fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
                labelPurchasedBy = Shipment.LabelPurchasedBy.BRAND,
                brandOwnerToken = Token.generate(),
            ).token
        }

    private fun findTracker(
        session: ReadSession,
        dbShipment: DbShippingShipment,
        carrier: ShipmentTrackingCarrier,
        now: DateTime,
    ): DbShipmentTracker? = ShipmentTrackerQueries.findShipmentTrackers(
        session = session,
        dbShipment = dbShipment,
        carrier = carrier,
        trackingCode = dbShipment.trackingCode,
        now = now,
    ).firstOrNull()

    private fun assertTrackerMatches(
        session: ReadSession,
        shipmentTracker: ShipmentTracker,
        dbShipmentTracker: DbShipmentTracker?,
        dbShipment: DbShippingShipment,
    ) {
        assertThat(dbShipmentTracker).isNotNull()
        with(dbShipmentTracker!!) {
            assertThat(trackingCode).isEqualTo(shipmentTracker.trackingCode)
            assertThat(carrier).isEqualTo(shipmentTracker.carrier)
            assertThat(vendor).isEqualTo(shipmentTracker.vendor)
            assertThat(vendorTrackerId).isEqualTo(shipmentTracker.vendorTrackerId)
            assertThat(vendorShipmentId).isEqualTo(shipmentTracker.vendorShipmentId)
            assertThat(status).isEqualTo(shipmentTracker.status)
            assertThat(trackingUrl).isEqualTo(shipmentTracker.trackingUrl)
            assertThat(shipment).isEqualTo(dbShipment)
        }
    }
}
