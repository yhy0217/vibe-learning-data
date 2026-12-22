package com.faire.shipping.ecl

import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.ecl.EntityChangeLogOperation.ADD
import com.faire.ecl.EntityChangeLogOperation.REPLACE
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.shipments.DbShipmentTrackerFactory
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.SHIPPING_ENTITY_CHANGE_LOG
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingEntityChangeLogListenerTest {
    @MiskTestModule
    val module = TestShippingAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var shippingEntityChangeLogKinesisRecorder: ShippingEntityChangeLogKinesisRecorder

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var dbShipmentTrackerFactory: DbShipmentTrackerFactory

    @Test
    fun `shipment tracker creations are tracked in the entity change log`() {
        val createTime = clock.currentInstant()

        transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(
                session = session,
                trackingCode = "123456",
                brandOwnerToken = Token.generate(),
            )
            dbShipmentTrackerFactory.create(
                session = session,
                trackingCode = "123456",
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = "vendor123",
                vendorShipmentId = "shipment123",
                status = TrackingStatus.PRE_TRANSIT,
                shipment = dbShipment,
                trackingUrl = "https://track.example.com/",
                shipmentTracker = sampleShipmentTracker(TrackingStatus.PRE_TRANSIT),
            )
        }

        val kinesisAddLogs = popKinesisRecords().filter { it.tableName == "shipment_trackers" }
        assertThat(kinesisAddLogs).hasSizeGreaterThanOrEqualTo(2)
        assertThat(kinesisAddLogs).allSatisfy { log ->
            assertThat(log.operation).isEqualTo(ADD)
            assertThat(log.changedAt).isEqualTo(createTime)
        }
        assertThat(kinesisAddLogs.map { it.columnName }).contains(
            "trackingCode",
            "status",
        )
    }

    @Test
    fun `updates to shipment trackers are tracked in the entity change log`() {
        val entityId = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(
                session = session,
                trackingCode = "123456",
                brandOwnerToken = Token.generate(),
            )
            dbShipmentTrackerFactory.create(
                session = session,
                trackingCode = "123456",
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = "vendor123",
                vendorShipmentId = "shipment123",
                status = TrackingStatus.PRE_TRANSIT,
                shipment = dbShipment,
                trackingUrl = "https://track.example.com/",
                shipmentTracker = sampleShipmentTracker(TrackingStatus.PRE_TRANSIT),
            ).id
        }
        popKinesisRecords()

        clock.advance(1_000)
        val updateTime = clock.currentInstant()
        transactor.callPrimary { session ->
            val tracker = session.load(entityId)
            tracker.status = TrackingStatus.IN_TRANSIT
            session.update(tracker)
        }

        val kinesisReplaceLogs = popKinesisRecords().filter { it.tableName == "shipment_trackers" }
        assertThat(kinesisReplaceLogs).isNotEmpty()
        assertThat(kinesisReplaceLogs).allSatisfy { log ->
            assertThat(log.entityId).isEqualTo(entityId)
            assertThat(log.operation).isEqualTo(REPLACE)
            assertThat(log.changedAt).isEqualTo(updateTime)
        }
        assertThat(kinesisReplaceLogs).anySatisfy { log ->
            assertThat(log.columnName).isEqualTo("status")
            assertThat(log.oldValue).isEqualTo("PRE_TRANSIT")
            assertThat(log.newValue).isEqualTo("IN_TRANSIT")
        }
    }

    private fun sampleShipmentTracker(status: TrackingStatus): ShipmentTracker {
        return ShipmentTracker(
            trackingCode = "123456",
            carrier = ShipmentTrackingCarrier.UPS,
            vendor = ShipmentTrackingVendor.EASY_POST,
            vendorTrackerId = "vendor123",
            status = status,
            trackingUrl = "https://track.example.com/",
        )
    }

    private fun popKinesisRecords(): List<ShippingEntityChangeLog> {
        shippingEntityChangeLogKinesisRecorder.flush()
        return kinesisFirehoseClient.popRecords(SHIPPING_ENTITY_CHANGE_LOG)
            .map { it as ShippingEntityChangeLog }
    }
}
