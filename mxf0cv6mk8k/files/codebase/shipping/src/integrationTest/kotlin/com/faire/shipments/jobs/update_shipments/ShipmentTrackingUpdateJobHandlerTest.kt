package com.faire.shipments.jobs.update_shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.Shipment
import com.faire.proto.data.Shipment.FulfillmentMethod.THIRD_PARTY_BILLING
import com.faire.proto.data.Shipment.TrackingStatus.DELIVERED
import com.faire.proto.data.Shipment.TrackingStatus.IN_TRANSIT
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.easypost.EasyPostTracker.Status
import com.faire.proto.easypost.EasyPostTracker.Status.delivered
import com.faire.proto.easypost.EasyPostTracker.Status.failure
import com.faire.proto.easypost.EasyPostTracker.Status.in_transit
import com.faire.proto.easypost.EasyPostTrackingDetail
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingDetail
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor.EASY_POST
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor.SAPIENT
import com.faire.settings.SettingsMutator
import com.faire.settings.ShippingShipmentSetting.ENABLE_BRAND_PROVIDED_CARRIER_PROVIDER_RESOLUTION_261129
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentTrackingUpdateEvent
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class ShipmentTrackingUpdateJobHandlerTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var handler: ShippingShipmentTrackingUpdateJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    fun `EASY_POST in_transit event mutates DbShippingShipment provider, deliveryEtaAt, easyPostTracker, and advances state`() {
        val easyPostShipmentId = "shp_for_handler_test"
        val deliveryEtaAt = clock.currentDateTime().plusDays(2)
        val now = clock.currentDateTime()

        val brandToken = shippingBrandSeeder.create()
        val shipmentToken = transactor.callPrimary { session ->
            val shipment = dbShipmentFactory.create(
                session,
                easyPostShipmentId = easyPostShipmentId,
                trackingCode = "TRACK_$easyPostShipmentId",
                fulfillmentMethod = THIRD_PARTY_BILLING,
            )
            // Owner set so resolve-then-route has an owner to resolve.
            shipment.setOwningEntity(brandToken)
            session.update(shipment)
            shipment.token
        }

        val tracker = EasyPostTracker(
            shipment_id = easyPostShipmentId,
            status = in_transit,
            carrier = ShipmentTrackingCarrier.UPS.toString(),
            tracking_details = listOf(
                EasyPostTrackingDetail(status = in_transit, datetime = now.toString()),
            ),
            est_delivery_date = deliveryEtaAt.toString(),
        )

        val result = handle(
            ShipmentTrackingUpdateJob(
                event = ShipmentTrackingUpdateEvent(
                    shipmentToken = shipmentToken,
                    shipmentTrackingVendor = EASY_POST,
                    provider = ShipmentCarrier.UPS,
                    deliveryEtaAt = deliveryEtaAt,
                    easyPostTracker = tracker,
                ),
            ),
        )

        assertThat(result).isEqualTo(JobRun.done())

        transactor.callPrimary { session ->
            val updated = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(updated.provider).isEqualTo(ShipmentCarrier.UPS)
            assertThat(updated.deliveryEtaAt).isEqualTo(deliveryEtaAt)
            assertThat(updated.easyPostTracker?.shipment_id).isEqualTo(easyPostShipmentId)
            assertThat(updated.easyPostTracker?.status).isEqualTo(in_transit)
            assertThat(updated.trackingStatus).isEqualTo(IN_TRANSIT)
            assertThat(updated.inTransitAt).isNotNull()
        }
    }

    @Test
    fun `EASY_POST delivered event advances DbShippingShipment to delivered`() {
        val easyPostShipmentId = "shp_for_delivered_test"
        val deliveredAt = clock.currentDateTime()
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(
                session,
                brandOwnerToken = Token.generate(),
                easyPostShipmentId = easyPostShipmentId,
                trackingCode = "TRACK_$easyPostShipmentId",
                fulfillmentMethod = THIRD_PARTY_BILLING,
            ).token
        }

        val tracker = trackerFor(
            easyPostShipmentId = easyPostShipmentId,
            status = delivered,
            statusDatetime = deliveredAt,
        )
        handle(ShipmentTrackingUpdateJob(easyPostEventFor(shipmentToken, tracker)))

        transactor.callPrimary { session ->
            val updated = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(updated.trackingStatus).isEqualTo(DELIVERED)
            assertThat(updated.deliveredAt).isNotNull()
        }
    }

    @Test
    fun `EASY_POST failure event sets DbShippingShipment failedAt`() {
        val easyPostShipmentId = "shp_for_failure_test"
        val failedAt = clock.currentDateTime()
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(
                session,
                brandOwnerToken = Token.generate(),
                easyPostShipmentId = easyPostShipmentId,
                trackingCode = "TRACK_$easyPostShipmentId",
                fulfillmentMethod = THIRD_PARTY_BILLING,
            ).token
        }

        val tracker = trackerFor(
            easyPostShipmentId = easyPostShipmentId,
            status = failure,
            statusDatetime = failedAt,
        )
        handle(ShipmentTrackingUpdateJob(easyPostEventFor(shipmentToken, tracker)))

        transactor.callPrimary { session ->
            val updated = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(updated.failedAt).isEqualTo(failedAt)
        }
    }

    @Test
    fun `SAPIENT in_transit event sets DbShippingShipment inTransitAt`() {
        val inTransitAt = clock.currentDateTime()
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(
                session,
                brandOwnerToken = Token.generate(),
                trackingCode = "TRACK_sapient_in_transit",
                fulfillmentMethod = THIRD_PARTY_BILLING,
            ).token
        }

        val sapientTracker = ShipmentTracker(
            trackingDetails = listOf(
                ShipmentTrackingDetail(status = IN_TRANSIT, updatedAt = inTransitAt.toString()),
            ),
        )

        val result = handle(
            ShipmentTrackingUpdateJob(
                event = ShipmentTrackingUpdateEvent(
                    shipmentToken = shipmentToken,
                    shipmentTrackingVendor = SAPIENT,
                    sapientTracker = sapientTracker,
                ),
            ),
        )

        assertThat(result).isEqualTo(JobRun.done())

        transactor.callPrimary { session ->
            val updated = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(updated.inTransitAt).isNotNull()
        }
    }

    @Test
    fun `EASY_POST event with missing easyPostTracker is a no-op and returns done`() {
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session, brandOwnerToken = Token.generate()).token
        }

        val result = handle(
            ShipmentTrackingUpdateJob(
                event = ShipmentTrackingUpdateEvent(
                    shipmentToken = shipmentToken,
                    shipmentTrackingVendor = EASY_POST,
                    easyPostTracker = null,
                ),
            ),
        )

        assertThat(result).isEqualTo(JobRun.done())

        transactor.callPrimary { session ->
            val unchanged = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(unchanged.easyPostTracker).isNull()
            assertThat(unchanged.inTransitAt).isNull()
        }
    }

    @Test
    fun `EASY_POST event rechecks the brand-provided tracking code validity against the tracker carrier`() {
        assertThat(handleTypedCarrierShipment(enabled = true)).isTrue()
    }

    @Test
    fun `EASY_POST event leaves the brand-provided tracking code validity alone when the setting is off`() {
        assertThat(handleTypedCarrierShipment(enabled = false)).isNull()
    }

    private fun handleTypedCarrierShipment(enabled: Boolean): Boolean? {
        settingsMutator.writeSingleValue(ENABLE_BRAND_PROVIDED_CARRIER_PROVIDER_RESOLUTION_261129, enabled)
        val brandToken = shippingBrandSeeder.create()
        val shipmentToken = transactor.callPrimary { session ->
            val shipment = dbShipmentFactory.create(
                session,
                trackingCode = "9400111899223197428490",
                fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
                labelPurchasedBy = Shipment.LabelPurchasedBy.BRAND,
                brandProvidedShippingProviderName = "Bob's Couriers",
            )
            shipment.setOwningEntity(brandToken)
            session.update(shipment)
            shipment.token
        }

        handle(
            ShipmentTrackingUpdateJob(
                event = easyPostEventFor(
                    shipmentToken,
                    EasyPostTracker(id = "trk_typed_carrier", carrier = "USPS"),
                ),
            ),
        )

        return transactor.callPrimaryReadOnly { session ->
            ShippingShipmentQueries.findByToken(session, shipmentToken).isBrandProvidedTrackingCodeValid
        }
    }

    private fun trackerFor(
        easyPostShipmentId: String,
        status: Status,
        statusDatetime: DateTime,
    ): EasyPostTracker {
        return EasyPostTracker(
            shipment_id = easyPostShipmentId,
            status = status,
            carrier = ShipmentTrackingCarrier.UPS.toString(),
            tracking_details = listOf(
                EasyPostTrackingDetail(status = status, datetime = statusDatetime.toString()),
            ),
        )
    }

    private fun easyPostEventFor(
        shipmentToken: Token<SHIPMENT>,
        tracker: EasyPostTracker,
    ): ShipmentTrackingUpdateEvent {
        return ShipmentTrackingUpdateEvent(
            shipmentToken = shipmentToken,
            shipmentTrackingVendor = EASY_POST,
            easyPostTracker = tracker,
        )
    }

    /** Runs the handler in an action scope (as the MqJob runner does) so route() has a scope. */
    private fun handle(job: ShipmentTrackingUpdateJob): JobRun =
        actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(job)
        }
}
