package com.faire.shipping.persistence.queries

import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import com.faire.proto.data.Shipment
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShippingAppName.SHIPPING_APP_NAME
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.ShippingAppConfig
import com.faire.shipping.persistence.entities.DbEasyPostShipment
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingPhysicalMeasurements
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.google.inject.multibindings.Multibinder
import jakarta.inject.Inject
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.tuple
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING
import java.time.Duration

@TagProductArea(ProductArea.SHIPPING)
internal class TestShippingShipmentQueriesModule : ReusableTestModule() {
    override fun configure() {
        val config = MiskConfig.load<ShippingAppConfig>(SHIPPING_APP_NAME, TESTING)
        install(ConfigModule.create(SHIPPING_APP_NAME, config))
        install(
            BaseFaireMiskTestModule(
                serviceName = SHIPPING_APP_NAME,
                webConfig = config.web,
                installSettings = true,
                installNoopStringTranslator = true,
            ),
        )
        install(TestCockroachDbModule(SHIPPING_APP_NAME, migrationResourcePath = SHIPPING_CRDB_MIGRATION_PATH))
        install(
            EntitiesModule(
                DbShippingShipment::class,
                DbShipmentTracker::class,
                DbShippingPhysicalMeasurements::class,
                DbEasyPostShipment::class,
            ),
        )
        install(ShippingCrdbSchemaSuppressionsModule)
        Multibinder.newSetBinder(
            binder(),
            typeLiteral<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>(),
        )
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingShipmentQueriesTest {
    @MiskTestModule
    val module = TestShippingShipmentQueriesModule()

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShippingShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `findShipmentTokensByNormalizedTrackingCodes matches a punctuated tracking code on CockroachDB`() {
        val dbShipment = transactor.callPrimary { session ->
            assertThat(session.isCockroachDB()).isTrue()
            dbShippingShipmentFactory.create(
                session = session,
                trackingCode = "1Z 999-AA1 23456784",
                trackingCodeUpdatedAt = clock.currentDateTime(),
            )
        }

        val found = transactor.callReplicaReadOnly { session ->
            ShippingShipmentQueries.findShipmentTokensByNormalizedTrackingCodes(
                session = session,
                normalizedTrackingCodes = listOf("1Z999AA123456784"),
                now = clock.currentDateTime(),
            )
        }

        assertThat(found.getValue("1Z999AA123456784").map { it.shipmentToken }).containsExactly(dbShipment.token)
    }

    @Test
    fun `findShipmentTokensByNormalizedTrackingCodes returns the carrier, fulfillment method and creation time`() {
        val swfShipment = transactor.callPrimary { session ->
            dbShippingShipmentFactory.create(
                session = session,
                trackingCode = "794657894653",
                provider = ShipmentCarrier.UPS_DAP,
                fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_WITH_FAIRE,
                trackingCodeUpdatedAt = clock.currentDateTime(),
            )
        }
        val providerlessShipment = transactor.callPrimary { session ->
            dbShippingShipmentFactory.create(
                session = session,
                trackingCode = "794657894653",
                fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
                trackingCodeUpdatedAt = clock.currentDateTime(),
            )
        }

        val found = transactor.callReplicaReadOnly { session ->
            ShippingShipmentQueries.findShipmentTokensByNormalizedTrackingCodes(
                session = session,
                normalizedTrackingCodes = listOf("794657894653"),
                now = clock.currentDateTime(),
            )
        }

        assertThat(found.getValue("794657894653"))
            .extracting({ it.shipmentToken }, { it.provider }, { it.fulfillmentMethod }, { it.createdAt.millis })
            .containsExactlyInAnyOrder(
                tuple(
                    swfShipment.token,
                    ShipmentCarrier.UPS_DAP,
                    Shipment.FulfillmentMethod.SHIP_WITH_FAIRE,
                    swfShipment.createdAt.millis,
                ),
                tuple(
                    providerlessShipment.token,
                    null,
                    Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
                    providerlessShipment.createdAt.millis,
                ),
            )
    }

    @Test
    fun `findShipmentTokensByNormalizedTrackingCodes returns every shipment sharing a recycled code`() {
        val shipmentTokens = transactor.callPrimary { session ->
            listOf(
                dbShippingShipmentFactory.create(
                    session = session,
                    trackingCode = "794657894653",
                    trackingCodeUpdatedAt = clock.currentDateTime(),
                ).token,
                dbShippingShipmentFactory.create(
                    session = session,
                    trackingCode = "794657894653",
                    trackingCodeUpdatedAt = clock.currentDateTime(),
                ).token,
            )
        }

        val found = transactor.callReplicaReadOnly { session ->
            ShippingShipmentQueries.findShipmentTokensByNormalizedTrackingCodes(
                session = session,
                normalizedTrackingCodes = listOf("794657894653"),
                now = clock.currentDateTime(),
            )
        }

        assertThat(found.getValue("794657894653").map { it.shipmentToken })
            .containsExactlyInAnyOrderElementsOf(shipmentTokens)
    }

    @Test
    fun `findShipmentTokensByNormalizedTrackingCodes excludes shipments outside the recycle window`() {
        transactor.callPrimary { session ->
            dbShippingShipmentFactory.create(session = session, trackingCode = "794657894653")
        }

        val found = transactor.callReplicaReadOnly { session ->
            ShippingShipmentQueries.findShipmentTokensByNormalizedTrackingCodes(
                session = session,
                normalizedTrackingCodes = listOf("794657894653"),
                now = clock.currentDateTime().plusMonths(7),
            )
        }

        assertThat(found).isEmpty()
    }

    @Test
    fun `findShipmentTokensByNormalizedTrackingCodes includes an older shipment re-tracked within the window`() {
        val dbShipment = transactor.callPrimary { session ->
            dbShippingShipmentFactory.create(
                session = session,
                trackingCode = "794657894653",
                trackingCodeUpdatedAt = clock.currentDateTime().plusMonths(6),
            )
        }

        val found = transactor.callReplicaReadOnly { session ->
            ShippingShipmentQueries.findShipmentTokensByNormalizedTrackingCodes(
                session = session,
                normalizedTrackingCodes = listOf("794657894653"),
                now = clock.currentDateTime().plusMonths(7),
            )
        }

        assertThat(found.getValue("794657894653").map { it.shipmentToken }).containsExactly(dbShipment.token)
    }

    @Test
    fun `findShipmentTokensByNormalizedTrackingCodes omits unknown codes and returns empty for empty input`() {
        assertThat(
            transactor.callReplicaReadOnly { session ->
                ShippingShipmentQueries.findShipmentTokensByNormalizedTrackingCodes(
                    session = session,
                    normalizedTrackingCodes = listOf("794657894653"),
                    now = clock.currentDateTime(),
                )
            },
        ).isEmpty()
        assertThat(
            transactor.callReplicaReadOnly { session ->
                ShippingShipmentQueries.findShipmentTokensByNormalizedTrackingCodes(
                    session = session,
                    normalizedTrackingCodes = listOf(),
                    now = clock.currentDateTime(),
                )
            },
        ).isEmpty()
    }

    @Test
    fun `findShipmentTokensByNormalizedTrackingCodes groups matches by tracking code for multiple codes`() {
        val first = transactor.callPrimary { session ->
            dbShippingShipmentFactory.create(
                session = session,
                trackingCode = "875384370473",
                provider = ShipmentCarrier.FEDEX,
                trackingCodeUpdatedAt = clock.currentDateTime(),
            )
        }
        clock.advance(Duration.ofSeconds(1))
        val second = transactor.callPrimary { session ->
            dbShippingShipmentFactory.create(
                session = session,
                trackingCode = "1Z999AA123456784",
                provider = ShipmentCarrier.UPS_DAP,
                trackingCodeUpdatedAt = clock.currentDateTime(),
            )
        }

        val found = transactor.callReplicaReadOnly { session ->
            ShippingShipmentQueries.findShipmentTokensByNormalizedTrackingCodes(
                session = session,
                normalizedTrackingCodes = listOf("875384370473", "1Z999AA123456784", "UNKNOWN123"),
                now = clock.currentDateTime(),
            )
        }

        assertThat(found.keys).containsExactlyInAnyOrder("875384370473", "1Z999AA123456784")
        assertThat(found.getValue("875384370473").map { it.shipmentToken }).containsExactly(first.token)
        assertThat(found.getValue("1Z999AA123456784").map { it.shipmentToken }).containsExactly(second.token)
    }
}
