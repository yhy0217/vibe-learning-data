package com.faire.shipments

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import com.faire.proto.shipping.ShipmentInsurance
import com.faire.shipments.backend_views.DbMigratingShippingAddressView
import com.faire.shipments.backend_views.DbMigratingShippingAddressViewById
import com.faire.shipments.backend_views.DbMigratingShippingBrandViewById
import com.faire.shipments.backend_views.DbMonolithReplicatedShipment
import com.faire.shipments.backend_views.DbShippingRetailerViewById
import com.faire.shipments.backend_views.DbShippingShipmentView
import com.faire.shipping.persistence.entities.DbEasyPostShipment
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingPhysicalMeasurements
import com.faire.shipping.persistence.entities.DbShippingShipment
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.SHIPPING)
internal class DbShipmentInsuranceTest {
    @get:Rule
    val rule = FairePersistenceTestRule.Builder()
        .withoutSchemaValidation()
        // The shipping app jar on the classpath carries CRDB-only migrations under
        // db/migration/com/faire/shipping; scope to the backend path so Flyway runs only the
        // shared MySQL migrations against the MySQL test instance.
        .withMigrationResourcePath("db/migration/com/faire/backend")
        .extraModules(
            // Only the entities reachable from the DbShipmentInsurance <-> shipment graph
            // (Hibernate requires every @OneToMany/@ManyToOne target to be a mapped entity),
            // rather than the whole ShippingMigratingEntitiesModule.
            EntitiesModule(
                DbShippingShipment::class,
                DbShipmentTracker::class,
                DbShippingPhysicalMeasurements::class,
                DbShippingShipmentView::class,
                DbShipmentInsurance::class,
                DbScheduledPickup::class,
                DbScheduledPickupShipment::class,
                DbMonolithReplicatedShipment::class,
                DbMigratingShippingAddressView::class,
                DbMigratingShippingAddressViewById::class,
                DbShippingRetailerViewById::class,
                DbMigratingShippingBrandViewById::class,
                DbEasyPostShipment::class,
            ),
        )
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShippingShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var dbShipmentInsuranceFactory: DbShipmentInsurance.Factory

    @Test
    fun `should be able to create a DbShipmentInsurance entity`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShippingShipmentFactory.create(session)
            val dbShipmentInsurance = dbShipmentInsuranceFactory.create(
                session = session,
                status = ShipmentInsurance.Status.ACTIVE,
                provider = ShipmentInsurance.Provider.EASY_POST,
                costMinor = 10L,
                costCurrency = CurrencyUnit.USD,
                shipment = dbShipment,
            )

            with(dbShipmentInsurance) {
                assertThat(status).isEqualTo(ShipmentInsurance.Status.ACTIVE)
                assertThat(provider).isEqualTo(ShipmentInsurance.Provider.EASY_POST)
                assertThat(cost).isEqualToUSD(10L)
            }

            dbShipment.token
        }

        transactor.callPrimaryReadOnly { session ->
            val existingDbShipmentInsurance = ShipmentInsuranceQueries.singleOrNullByShipmentToken(session, shipmentToken)

            with(existingDbShipmentInsurance!!) {
                assertThat(status).isEqualTo(ShipmentInsurance.Status.ACTIVE)
                assertThat(provider).isEqualTo(ShipmentInsurance.Provider.EASY_POST)
                assertThat(cost).isEqualToUSD(10L)
            }
        }
    }
}
