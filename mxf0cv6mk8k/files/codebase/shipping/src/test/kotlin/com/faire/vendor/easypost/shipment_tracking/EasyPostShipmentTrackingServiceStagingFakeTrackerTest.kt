package com.faire.vendor.easypost.shipment_tracking

import com.faire.core.env.Env
import com.faire.core.env.RealEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.settings.Settings
import com.faire.settings.ShippingShipmentSetting.CREATE_STAGING_SHIPPING_TRACKERS_FOR_TEST_CODES
import com.faire.shipments.CoreShipmentSetting.CARRIERS_TO_SKIP_TRACKER_DETECTION_FOR
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.shipment_tracking.ShipmentTrackerWriter
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.queries.ShipmentTrackerQueries
import com.faire.shipping.proto.GetOrCreateShipmentTrackerRpcRequest.ShipmentTrackingData
import com.faire.shipping.trackers.actions.StagingTrackingCodeOverrideResolver
import com.faire.vendor.easypost.api.EasyPostShipmentTrackingApi
import com.faire.vendor.easypost.api.EasyPostShippingClient
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SHIPMENT_TOKEN = "s_pallet1"
private const val OTHER_SHIPMENT_TOKEN = "s_pallet2"
private const val IN_TRANSIT_PALLET_PRO = "PRO-IN_TRANSIT-123"
private const val REAL_TRACKER_ID = "trk_50a8cfc37446450c9e2148d240ee8ede"

@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostShipmentTrackingServiceStagingFakeTrackerTest {
    @BeforeEach
    fun setUp() {
        mockkObject(ShipmentTrackerQueries)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ShipmentTrackerQueries)
    }

    private val easyPostShipmentTrackingApi = mockk<EasyPostShipmentTrackingApi>(relaxed = true)
    private val easyPostClient = mockk<EasyPostShippingClient>(relaxed = true)
    private val shipmentTrackerWriter = mockk<ShipmentTrackerWriter>(relaxed = true)
    private val clock = mockk<Clock> {
        every { currentDateTime() } returns DateTime(2026, 11, 18, 12, 0, DateTimeZone.UTC)
    }
    private val readSession = mockk<ReadSession>()
    private val transactor = mockk<Transactor> {
        every { callReplicaReadOnly<Any?>(any()) } answers { firstArg<(ReadSession) -> Any?>().invoke(readSession) }
    }
    private val settings = mockk<Settings> {
        every { get(CARRIERS_TO_SKIP_TRACKER_DETECTION_FOR) } returns setOf("Costco Freight")
        every { get(CREATE_STAGING_SHIPPING_TRACKERS_FOR_TEST_CODES) } returns true
    }

    @Test
    fun `getOrCreateTracker creates a fake tracker for a staging pallet shipment without calling EasyPost`() {
        val tracker = service(Env.STAGING2).getOrCreateTracker(
            trackingData(trackingCode = IN_TRANSIT_PALLET_PRO, carrier = ShipmentCarrier.AAA_COOPER),
        )

        assertThat(tracker?.status).isEqualTo(TrackingStatus.IN_TRANSIT)
        assertThat(tracker?.carrier).isEqualTo(ShipmentTrackingCarrier.AAA_COOPER)
        verify(exactly = 1) { shipmentTrackerWriter.saveTracker(tracker, IN_TRANSIT_PALLET_PRO, SHIPMENT_TOKEN) }
        verify(exactly = 0) { easyPostShipmentTrackingApi.createTracker(any(), any()) }
        verify(exactly = 0) { easyPostShipmentTrackingApi.getTrackerById(any(), any()) }
    }

    @Test
    fun `getOrCreateTracker returns the fake tracker again for an existing fake tracker id`() {
        val created = service(Env.STAGING2).getOrCreateTracker(
            trackingData(trackingCode = IN_TRANSIT_PALLET_PRO, carrier = ShipmentCarrier.AAA_COOPER),
        )!!

        val recreated = service(Env.STAGING2).getOrCreateTracker(
            trackingData(
                trackingCode = IN_TRANSIT_PALLET_PRO,
                carrier = ShipmentCarrier.AAA_COOPER,
                vendorTrackerId = created.vendorTrackerId,
            ),
        )

        assertThat(recreated?.vendorTrackerId).isEqualTo(created.vendorTrackerId)
        verify(exactly = 0) { easyPostShipmentTrackingApi.getTrackerById(any(), any()) }
    }

    @Test
    fun `getTracker rebuilds a fake tracker from its stored row without calling EasyPost`() {
        val created = service(Env.STAGING2).getOrCreateTracker(
            trackingData(trackingCode = "PRO-FAILURE-1", carrier = ShipmentCarrier.XPO),
        )!!
        val storedAt = DateTime(2026, 11, 15, 9, 0, DateTimeZone.UTC)
        storedTracker(
            vendorTrackerId = created.vendorTrackerId!!,
            trackingCode = "PRO-FAILURE-1",
            carrier = ShipmentTrackingCarrier.XPO,
            createdAt = storedAt,
        )

        val tracker = service(Env.STAGING2).getTracker(ShipmentTrackingCarrier.XPO, created.vendorTrackerId!!)

        assertThat(tracker?.trackingCode).isEqualTo("PRO-FAILURE-1")
        assertThat(tracker?.status).isEqualTo(TrackingStatus.FAILURE)
        assertThat(tracker?.carrier).isEqualTo(ShipmentTrackingCarrier.XPO)
        assertThat(tracker?.vendorTrackerId).isEqualTo(created.vendorTrackerId)
        assertThat(tracker?.trackingDetails?.last()?.updatedAt).isEqualTo("2026-11-15T09:00:00Z")
        verify(exactly = 0) { easyPostShipmentTrackingApi.getTrackerById(any(), any()) }
    }

    @Test
    fun `getTracker reads back each shipment's own tracker when shipments share a tracking code`() {
        val xpoTracker = service(Env.STAGING2).getOrCreateTracker(
            trackingData(trackingCode = "PRO-FAILURE-1", carrier = ShipmentCarrier.XPO),
        )!!
        val aaaCooperTracker = service(Env.STAGING2).getOrCreateTracker(
            trackingData(
                trackingCode = "PRO-FAILURE-1",
                carrier = ShipmentCarrier.AAA_COOPER,
                shipmentToken = OTHER_SHIPMENT_TOKEN,
            ),
        )!!
        storedTracker(
            vendorTrackerId = xpoTracker.vendorTrackerId!!,
            trackingCode = "PRO-FAILURE-1",
            carrier = ShipmentTrackingCarrier.XPO,
            createdAt = DateTime(2026, 11, 10, 9, 0, DateTimeZone.UTC),
        )
        storedTracker(
            vendorTrackerId = aaaCooperTracker.vendorTrackerId!!,
            trackingCode = "PRO-FAILURE-1",
            carrier = ShipmentTrackingCarrier.AAA_COOPER,
            createdAt = DateTime(2026, 11, 15, 9, 0, DateTimeZone.UTC),
        )

        val xpoReadBack = service(Env.STAGING2).getTracker(ShipmentTrackingCarrier.XPO, xpoTracker.vendorTrackerId!!)
        val aaaCooperReadBack = service(Env.STAGING2)
            .getTracker(ShipmentTrackingCarrier.AAA_COOPER, aaaCooperTracker.vendorTrackerId!!)

        assertThat(xpoTracker.vendorTrackerId).isNotEqualTo(aaaCooperTracker.vendorTrackerId)
        assertThat(xpoReadBack?.carrier).isEqualTo(ShipmentTrackingCarrier.XPO)
        assertThat(xpoReadBack?.trackingDetails?.last()?.updatedAt).isEqualTo("2026-11-10T09:00:00Z")
        assertThat(aaaCooperReadBack?.carrier).isEqualTo(ShipmentTrackingCarrier.AAA_COOPER)
        assertThat(aaaCooperReadBack?.trackingDetails?.last()?.updatedAt).isEqualTo("2026-11-15T09:00:00Z")
    }

    @Test
    fun `getTracker returns null for a fake tracker id with no stored row`() {
        val created = service(Env.STAGING2).getOrCreateTracker(
            trackingData(trackingCode = "PRO-CANCELLED-1", carrier = ShipmentCarrier.XPO),
        )!!
        every { ShipmentTrackerQueries.findByVendorTrackerId(readSession, created.vendorTrackerId!!) } returns listOf()

        val tracker = service(Env.STAGING2).getTracker(ShipmentTrackingCarrier.XPO, created.vendorTrackerId!!)

        assertThat(tracker).isNull()
        verify(exactly = 0) { easyPostShipmentTrackingApi.getTrackerById(any(), any()) }
    }

    @Test
    fun `getTracker calls EasyPost for a real tracker id`() {
        service(Env.STAGING2).getTracker(ShipmentTrackingCarrier.FEDEX, REAL_TRACKER_ID)

        verify(exactly = 1) {
            easyPostShipmentTrackingApi.getTrackerById(ShipmentTrackingCarrier.FEDEX, REAL_TRACKER_ID)
        }
        verify(exactly = 0) { transactor.callReplicaReadOnly<Any?>(any()) }
    }

    @Test
    fun `getOrCreateTracker does not fake a tracker for a Ship with Faire shipment`() {
        val tracker = service(Env.STAGING2).getOrCreateTracker(
            trackingData(
                trackingCode = IN_TRANSIT_PALLET_PRO,
                carrier = ShipmentCarrier.AAA_COOPER,
                isShipWithFaire = true,
            ),
        )

        assertThat(tracker).isNull()
        verify(exactly = 0) { shipmentTrackerWriter.saveTracker(any(), any(), any()) }
    }

    @Test
    fun `getOrCreateTracker does not fake a tracker when the tracking code also has an error keyword`() {
        val tracker = service(Env.STAGING2).getOrCreateTracker(
            trackingData(trackingCode = "PRO-IN_TRANSIT-invalid", carrier = ShipmentCarrier.AAA_COOPER),
        )

        assertThat(tracker).isNull()
        verify(exactly = 0) { shipmentTrackerWriter.saveTracker(any(), any(), any()) }
    }

    @Test
    fun `getOrCreateTracker fakes a tracker when the tracking code also has the valid keyword`() {
        val tracker = service(Env.STAGING2).getOrCreateTracker(
            trackingData(trackingCode = "PRO-DELIVERED-valid", carrier = ShipmentCarrier.AAA_COOPER),
        )

        assertThat(tracker?.status).isEqualTo(TrackingStatus.DELIVERED)
    }

    @Test
    fun `getOrCreateTracker does not fake a tracker for a carrier that skips tracker detection`() {
        val tracker = service(Env.STAGING2).getOrCreateTracker(
            trackingData(
                trackingCode = IN_TRANSIT_PALLET_PRO,
                carrier = null,
                brandProvidedCarrier = "Costco Freight",
            ),
        )

        assertThat(tracker).isNull()
        verify(exactly = 0) { shipmentTrackerWriter.saveTracker(any(), any(), any()) }
    }

    @Test
    fun `getOrCreateTracker uses EasyPost for a state keyword tracking code in production`() {
        every { easyPostShipmentTrackingApi.createTracker(any(), any()) } returns null

        val tracker = service(Env.PRODUCTION).getOrCreateTracker(
            trackingData(trackingCode = IN_TRANSIT_PALLET_PRO, carrier = ShipmentCarrier.AAA_COOPER),
        )

        assertThat(tracker).isNull()
        verify(exactly = 1) {
            easyPostShipmentTrackingApi.createTracker(IN_TRANSIT_PALLET_PRO, ShipmentCarrier.AAA_COOPER)
        }
    }

    private fun service(envName: String): EasyPostShipmentTrackingService {
        val env = RealEnv(name = envName, infrastructureName = envName)
        return EasyPostShipmentTrackingService(
            easyPostShipmentTrackingApi = easyPostShipmentTrackingApi,
            easyPostClient = easyPostClient,
            shipmentTrackerWriter = shipmentTrackerWriter,
            settings = settings,
            env = env,
            stagingFakeTrackerFactory = StagingFakeTrackerFactory(env = env, clock = clock),
            stagingTrackingCodeOverrideResolver = StagingTrackingCodeOverrideResolver(),
            transactor = transactor,
        )
    }

    private fun storedTracker(
        vendorTrackerId: String,
        trackingCode: String,
        carrier: ShipmentTrackingCarrier,
        createdAt: DateTime,
    ) {
        val dbShipmentTracker = mockk<DbShipmentTracker> {
            every { this@mockk.trackingCode } returns trackingCode
            every { this@mockk.carrier } returns carrier
            every { this@mockk.createdAt } returns createdAt
        }
        every { ShipmentTrackerQueries.findByVendorTrackerId(readSession, vendorTrackerId) } returns
            listOf(dbShipmentTracker)
    }

    private fun trackingData(
        trackingCode: String,
        carrier: ShipmentCarrier?,
        brandProvidedCarrier: String? = null,
        vendorTrackerId: String? = null,
        isShipWithFaire: Boolean = false,
        shipmentToken: String = SHIPMENT_TOKEN,
    ): ShipmentTrackingData {
        return ShipmentTrackingData(
            carrier = carrier?.toClientString(),
            brandProvidedCarrier = brandProvidedCarrier,
            shipmentToken = shipmentToken,
            trackingCode = trackingCode,
            vendorTrackerId = vendorTrackerId,
            isShipWithFaire = isShipWithFaire,
        )
    }
}
