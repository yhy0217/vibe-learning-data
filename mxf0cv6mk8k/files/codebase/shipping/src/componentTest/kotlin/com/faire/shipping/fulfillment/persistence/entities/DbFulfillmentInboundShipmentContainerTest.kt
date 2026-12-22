package com.faire.shipping.fulfillment.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.shipping.InboundShipmentCreatedVia.CreatedVia
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.ContainerType
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.Status
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test
import javax.persistence.PersistenceException
import com.faire.proto.shipping.InboundShipmentStatus.Status as ShipmentStatus

private const val CARRIER = "UPS"
private const val TRACKING_CODE = "1Z999AA10123456784"
private const val EXTERNAL_CONTAINER_ID = "box_100"
private const val VENDOR_STATUS = "Arrived"
private val ARRIVED_AT = DateTime(2026, 1, 20, 9, 0)
private val COUNTING_STARTED_AT = DateTime(2026, 1, 21, 9, 0)
private val RECEIVED_AT = DateTime(2026, 1, 22, 9, 0)

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class DbFulfillmentInboundShipmentContainerTest {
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
    private lateinit var dbFulfillmentInboundShipmentFactory: DbFulfillmentInboundShipment.Factory

    @Inject
    private lateinit var dbFulfillmentInboundShipmentContainerFactory: DbFulfillmentInboundShipmentContainer.Factory

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Test
    fun `factory can create and round-trip a DbFulfillmentInboundShipmentContainer`() {
        val token = transactor.callPrimary { session ->
            val shipmentToken = createShipment(session).token
            dbFulfillmentInboundShipmentContainerFactory.create(
                session = session,
                inboundShipmentToken = shipmentToken,
                containerType = ContainerType.BOX,
                containerNumber = 1,
                status = Status.ARRIVED,
                carrier = CARRIER,
                trackingCode = TRACKING_CODE,
                externalContainerId = EXTERNAL_CONTAINER_ID,
                vendorStatus = VENDOR_STATUS,
                arrivedAt = ARRIVED_AT,
                countingStartedAt = COUNTING_STARTED_AT,
                receivedAt = RECEIVED_AT,
            ).token
        }

        transactor.callPrimaryReadOnly { session ->
            val entity = session.createYawnCriteria(DbFulfillmentInboundShipmentContainerTable) {
                addEq(it.token, token)
            }.uniqueResult()!!

            with(entity) {
                assertThat(this.token).isEqualTo(token)
                assertThat(containerType).isEqualTo(ContainerType.BOX)
                assertThat(containerNumber).isEqualTo(1)
                assertThat(status).isEqualTo(Status.ARRIVED)
                assertThat(carrier).isEqualTo(CARRIER)
                assertThat(trackingCode).isEqualTo(TRACKING_CODE)
                assertThat(externalContainerId).isEqualTo(EXTERNAL_CONTAINER_ID)
                assertThat(vendorStatus).isEqualTo(VENDOR_STATUS)
                assertThat(arrivedAt).isEqualTo(ARRIVED_AT)
                assertThat(countingStartedAt).isEqualTo(COUNTING_STARTED_AT)
                assertThat(receivedAt).isEqualTo(RECEIVED_AT)
                assertThat(version).isEqualTo(0L)
            }
        }
    }

    @Test
    fun `unique constraint on inbound_shipment and external_container_id rejects duplicates`() {
        val shipmentToken = transactor.callPrimary { session -> createShipment(session).token }

        transactor.callPrimary { session ->
            dbFulfillmentInboundShipmentContainerFactory.create(
                session = session,
                inboundShipmentToken = shipmentToken,
                containerType = ContainerType.BOX,
                containerNumber = 1,
                externalContainerId = "box_dup",
            )
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                dbFulfillmentInboundShipmentContainerFactory.create(
                    session = session,
                    inboundShipmentToken = shipmentToken,
                    containerType = ContainerType.BOX,
                    containerNumber = 2,
                    externalContainerId = "box_dup",
                )
            }
        }.isInstanceOf(PersistenceException::class.java)
            .hasCauseInstanceOf(ConstraintViolationException::class.java)
    }

    @Test
    fun `multiple containers with null external_container_id coexist under the unique key`() {
        val shipmentToken = transactor.callPrimary { session -> createShipment(session).token }

        transactor.callPrimary { session ->
            repeat(2) { index ->
                dbFulfillmentInboundShipmentContainerFactory.create(
                    session = session,
                    inboundShipmentToken = shipmentToken,
                    containerType = ContainerType.BOX,
                    containerNumber = index + 1,
                    externalContainerId = null,
                )
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val containers = session.createYawnCriteria(DbFulfillmentInboundShipmentContainerTable) {
                addEq(it.inboundShipmentToken, shipmentToken)
            }.list()

            assertThat(containers).hasSize(2)
            assertThat(containers.map { it.externalContainerId }).containsExactly(null, null)
        }
    }

    private fun createShipment(session: WriteSession): DbFulfillmentInboundShipment {
        return dbFulfillmentInboundShipmentFactory.create(
            session = session,
            brandToken = Token.generate<BRAND>(),
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            status = ShipmentStatus.AWAITING,
            packageType = PackageType.BOX,
            packagingStrategy = PackagingStrategy.PACKAGING_STRATEGY_UNKNOWN,
            createdVia = CreatedVia.BRAND_PORTAL,
        )
    }
}
