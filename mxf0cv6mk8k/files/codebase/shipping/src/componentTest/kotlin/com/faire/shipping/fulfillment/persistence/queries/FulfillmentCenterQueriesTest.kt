package com.faire.shipping.fulfillment.persistence.queries

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCenter
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val EXTERNAL_FULFILLMENT_CENTER_ID = "107"
private const val MISSING_EXTERNAL_ID = "missing"

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentCenterQueriesTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingOrdersEntitiesModule,
            ShippingCatalogsEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
        )
        .build()

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbFulfillmentCenterFactory: DbFulfillmentCenter.Factory

    @Test
    fun `singleOrNullByVendorAndExternalFulfillmentCenterId returns the matching vendor row`() {
        val (shipbobToken, otherVendorToken) = transactor.callPrimary { session ->
            val shipbob = dbFulfillmentCenterFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalFulfillmentCenterId = EXTERNAL_FULFILLMENT_CENTER_ID,
            )
            val otherVendor = dbFulfillmentCenterFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN,
                externalFulfillmentCenterId = EXTERNAL_FULFILLMENT_CENTER_ID,
            )
            shipbob.token to otherVendor.token
        }

        transactor.callPrimaryReadOnly { session ->
            val shipbob = FulfillmentCenterQueries.singleOrNullByVendorAndExternalFulfillmentCenterId(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalFulfillmentCenterId = EXTERNAL_FULFILLMENT_CENTER_ID,
            )!!
            val otherVendor = FulfillmentCenterQueries.singleOrNullByVendorAndExternalFulfillmentCenterId(
                session = session,
                fulfillmentVendor = FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN,
                externalFulfillmentCenterId = EXTERNAL_FULFILLMENT_CENTER_ID,
            )!!

            assertThat(shipbob.token).isEqualTo(shipbobToken)
            assertThat(otherVendor.token).isEqualTo(otherVendorToken)
            assertThat(shipbob.token).isNotEqualTo(otherVendor.token)
            assertThat(
                FulfillmentCenterQueries.singleOrNullByVendorAndExternalFulfillmentCenterId(
                    session = session,
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    externalFulfillmentCenterId = MISSING_EXTERNAL_ID,
                ),
            ).isNull()
        }
    }
}
