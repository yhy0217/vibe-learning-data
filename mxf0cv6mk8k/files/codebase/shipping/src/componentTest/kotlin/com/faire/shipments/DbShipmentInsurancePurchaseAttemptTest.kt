package com.faire.shipments

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import com.faire.proto.data.ShipmentInsurancePurchaseAttemptStatusEnum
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
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.SHIPPING)
internal class DbShipmentInsurancePurchaseAttemptTest {
    @get:Rule
    val rule = FairePersistenceTestRule.Builder()
        .withoutSchemaValidation()
        .withMigrationResourcePath("db/migration/com/faire/backend")
        .extraModules(
            EntitiesModule(
                DbShippingShipment::class,
                DbShipmentTracker::class,
                DbShippingPhysicalMeasurements::class,
                DbShippingShipmentView::class,
                DbShipmentInsurancePurchaseAttempt::class,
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
    private lateinit var dbShipmentInsurancePurchaseAttemptFactory: DbShipmentInsurancePurchaseAttempt.Factory

    @Test
    fun `should be able to create a DbShipmentInsurancePurchaseAttempt entity`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShippingShipmentFactory.create(session)
            val dbShipmentInsurancePurchaseAttempt = dbShipmentInsurancePurchaseAttemptFactory.create(
                session = session,
                status = ShipmentInsurancePurchaseAttemptStatusEnum.ShipmentInsurancePurchaseAttemptStatus.SUCCESS,
                shipment = dbShipment,
            )

            assertThat(dbShipmentInsurancePurchaseAttempt.status).isEqualTo(
                ShipmentInsurancePurchaseAttemptStatusEnum.ShipmentInsurancePurchaseAttemptStatus.SUCCESS,
            )

            dbShipment.token
        }

        transactor.callPrimaryReadOnly { session ->
            val existingDbShipmentInsurancePurchaseAttempt =
                ShipmentInsurancePurchaseAttemptQueries.findByShipmentToken(session, shipmentToken).single()

            assertThat(existingDbShipmentInsurancePurchaseAttempt.status).isEqualTo(
                ShipmentInsurancePurchaseAttemptStatusEnum.ShipmentInsurancePurchaseAttemptStatus.SUCCESS,
            )
        }
    }
}
