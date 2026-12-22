package com.faire.shipping.fulfillment.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCenter.Companion.Status
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.junit.Rule
import org.junit.Test
import javax.persistence.PersistenceException

private const val EXTERNAL_FC_ID = "107"
private const val DISPLAY_NAME = "US (IL) Midwest Hub 1"

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class DbFulfillmentCenterTest {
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
    private lateinit var dbFulfillmentCenterFactory: DbFulfillmentCenter.Factory

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Test
    fun `factory can create and round-trip a DbFulfillmentCenter`() {
        val address = Token.generate<ADDRESS>()

        val token = transactor.callPrimary { session ->
            dbFulfillmentCenterFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalFulfillmentCenterId = EXTERNAL_FC_ID,
                displayName = DISPLAY_NAME,
                addressToken = address,
            ).token
        }

        transactor.callPrimaryReadOnly { session ->
            val entity = session.createYawnCriteria(DbFulfillmentCenterTable) {
                addEq(it.token, token)
            }.uniqueResult()!!

            with(entity) {
                assertThat(this.token).isEqualTo(token)
                assertThat(fulfillmentVendor).isEqualTo(FulfillmentVendor.SHIPBOB)
                assertThat(externalFulfillmentCenterId).isEqualTo(EXTERNAL_FC_ID)
                assertThat(displayName).isEqualTo(DISPLAY_NAME)
                assertThat(addressToken).isEqualTo(address)
                assertThat(status).isEqualTo(Status.ACTIVE)
                assertThat(version).isEqualTo(0L)
            }
        }
    }

    @Test
    fun `unique constraint on fulfillment_vendor and external_fulfillment_center_id rejects duplicates`() {
        transactor.callPrimary { session ->
            dbFulfillmentCenterFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalFulfillmentCenterId = "107",
            )
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                dbFulfillmentCenterFactory.create(
                    session = session,
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    externalFulfillmentCenterId = "107",
                )
            }
        }.isInstanceOf(PersistenceException::class.java)
            .hasCauseInstanceOf(ConstraintViolationException::class.java)
    }

    @Test
    fun `the same external id can exist for different vendors`() {
        transactor.callPrimary { session ->
            dbFulfillmentCenterFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalFulfillmentCenterId = "8",
            )
            dbFulfillmentCenterFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN,
                externalFulfillmentCenterId = "8",
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val centers = listOf(FulfillmentVendor.SHIPBOB, FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN)
                .map { vendor ->
                    session.createYawnCriteria(DbFulfillmentCenterTable) {
                        addEq(it.fulfillmentVendor, vendor)
                        addEq(it.externalFulfillmentCenterId, "8")
                    }.uniqueResult()!!
                }

            assertThat(centers.map { it.token }).doesNotHaveDuplicates()
            assertThat(centers.map { it.fulfillmentVendor }).containsExactly(
                FulfillmentVendor.SHIPBOB,
                FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN,
            )
        }
    }
}
