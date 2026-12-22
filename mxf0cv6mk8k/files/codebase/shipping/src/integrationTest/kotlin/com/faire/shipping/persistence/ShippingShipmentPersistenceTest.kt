package com.faire.shipping.persistence

import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.easypost.EasyPostParcel
import com.faire.proto.easypost.EasyPostShipment
import com.faire.shipments.ShipmentEvent
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.persistence.entities.DbEasyPostShipment
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingShipmentPersistenceTest {

    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var easyPostShipmentFactory: DbEasyPostShipment.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `shipping service test code can create and fetch brand milestones`() {
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session).token
        }

        transactor.callReplicaReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment).isNotNull()
        }
    }

    @Test
    fun `brandProvidedShippingProviderName can be set and persisted`() {
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session).token
        }

        transactor.callPrimary { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            dbShipment.brandProvidedShippingProviderName = "Custom Carrier"
            session.update(dbShipment)
        }

        transactor.callPrimary { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.brandProvidedShippingProviderName).isEqualTo("Custom Carrier")
        }
    }

    @Test
    fun `normalizedTrackingCode is populated whenever the tracking code is written`() {
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session, trackingCode = "1Z 999-AA1 23456784").token
        }

        transactor.callPrimary { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.trackingCode).isEqualTo("1Z 999AA1 23456784")
            assertThat(dbShipment.normalizedTrackingCode).isEqualTo("1Z999AA123456784")

            dbShipment.updateTrackingCode("FX 123-456 789", clock.currentDateTime())
            session.update(dbShipment)
        }

        transactor.callPrimary { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.trackingCode).isEqualTo("FX 123456 789")
            assertThat(dbShipment.normalizedTrackingCode).isEqualTo("FX123456789")
        }
    }

    @Test
    @RunJobs
    fun `shipping service emits a shipment event when a shipment is updated`() {
        // If - a shipping shipment exists
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session).token
        }
        eventBus.clearEvents<ShipmentEvent>()

        // When - a shipment is updated
        transactor.callPrimary { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            dbShipment.valueOfGoods = moneyOf(10_00, CurrencyUnit.USD)
            session.update(dbShipment)
        }

        // Then - a shipment event is emitted
        assertThat(eventBus.takeEvents<ShipmentEvent>()).hasSize(1)
    }

    @Test
    @RunJobs
    fun `an EasyPost shipment update emits a shipment event carrying the writer's EasyPost version`() {
        val easyPostShipmentId = "shp_snapshot"
        val shipmentToken = transactor.callPrimary { session ->
            val dbEasyPostShipment = easyPostShipmentFactory.createOrUpdate(
                session,
                EasyPostShipment(id = easyPostShipmentId),
            )
            dbShipmentFactory.create(session, easyPostShipment = dbEasyPostShipment).token
        }
        clock.advance(1, TimeUnit.SECONDS)
        eventBus.clearEvents<ShipmentEvent>()

        transactor.callPrimary { session ->
            easyPostShipmentFactory.createOrUpdate(
                session,
                EasyPostShipment(
                    id = easyPostShipmentId,
                    parcel = EasyPostParcel(weight = 16.0f),
                    order_id = "order_snapshot",
                ),
            )
        }

        val easyPostShipmentVersion = transactor.callPrimaryReadOnly { session ->
            ShippingShipmentQueries.findByToken(session, shipmentToken).easyPostShipment!!.version
        }
        val shipmentEvent = eventBus.takeEvents<ShipmentEvent>().single { it.token == shipmentToken }
        with(shipmentEvent.easyPostShipment!!) {
            assertThat(version).isEqualTo(easyPostShipmentVersion)
            assertThat(parcel!!.weight).isEqualTo(16.0f)
            assertThat(orderId).isEqualTo("order_snapshot")
        }
    }

    @Test
    fun `setting easyPostShipment writes the scalar and reads back through it`() {
        val easyPostShipmentId = "shp_scalar_write"

        val shipmentToken = transactor.callPrimary { session ->
            val dbEasyPostShipment = easyPostShipmentFactory.createOrUpdate(
                session,
                EasyPostShipment(id = easyPostShipmentId),
            )
            val dbShipment = dbShipmentFactory.create(session, easyPostShipment = dbEasyPostShipment)
            session.update(dbShipment)
            dbShipment.token
        }

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.easyPostShipmentId).isEqualTo(easyPostShipmentId)
            assertThat(dbShipment.easyPostShipment?.shipmentId).isEqualTo(easyPostShipmentId)
        }
    }

    @Test
    fun `clearing easyPostShipment clears the scalar`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbEasyPostShipment = easyPostShipmentFactory.createOrUpdate(
                session,
                EasyPostShipment(id = "shp_to_clear"),
            )
            val dbShipment = dbShipmentFactory.create(session, easyPostShipment = dbEasyPostShipment)
            session.update(dbShipment)
            dbShipment.token
        }

        transactor.callPrimary { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            dbShipment.easyPostShipment = null
            session.update(dbShipment)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.easyPostShipmentId).isNull()
            assertThat(dbShipment.easyPostShipment).isNull()
        }
    }

    @Test
    @RunJobs
    fun `an EasyPost shipment update emits a shipment event for every shipment that references it`() {
        val sharedEasyPostShipmentId = "shp_shared"
        val (owningShipmentTokens, otherShipmentToken) = transactor.callPrimary { session ->
            val sharedEasyPostShipment = easyPostShipmentFactory.createOrUpdate(
                session,
                EasyPostShipment(id = sharedEasyPostShipmentId),
            )
            val otherEasyPostShipment = easyPostShipmentFactory.createOrUpdate(
                session,
                EasyPostShipment(id = "shp_unshared"),
            )
            val owningShipmentTokens = listOf(
                dbShipmentFactory.create(session, easyPostShipment = sharedEasyPostShipment).token,
                dbShipmentFactory.create(session, easyPostShipment = sharedEasyPostShipment).token,
            )
            owningShipmentTokens to dbShipmentFactory.create(session, easyPostShipment = otherEasyPostShipment).token
        }
        clock.advance(1, TimeUnit.SECONDS)
        eventBus.clearEvents<ShipmentEvent>()

        transactor.callPrimary { session ->
            easyPostShipmentFactory.createOrUpdate(
                session,
                EasyPostShipment(id = sharedEasyPostShipmentId, parcel = EasyPostParcel(weight = 16.0f)),
            )
        }

        val shipmentEventTokens = eventBus.takeEvents<ShipmentEvent>().map { it.token }
        assertThat(shipmentEventTokens).containsExactlyInAnyOrderElementsOf(owningShipmentTokens)
        assertThat(shipmentEventTokens).doesNotContain(otherShipmentToken)
    }
}
