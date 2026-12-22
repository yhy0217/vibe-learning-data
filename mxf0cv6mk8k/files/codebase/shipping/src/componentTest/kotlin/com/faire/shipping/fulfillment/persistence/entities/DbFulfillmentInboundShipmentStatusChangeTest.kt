package com.faire.shipping.fulfillment.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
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
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import javax.persistence.PersistenceException

private const val VENDOR_STATUS_PROCESSING = "Processing"
private const val EXTERNAL_STATUS_ID_AWAITING = "0"
private const val EXTERNAL_STATUS_ID_ARRIVED = "1"
private const val EXTERNAL_STATUS_ID_PROCESSING = "8"
private const val EXTERNAL_STATUS_ID_COMPLETED = "10"

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class DbFulfillmentInboundShipmentStatusChangeTest {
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
    private lateinit var dbFulfillmentInboundShipmentStatusChangeFactory:
        DbFulfillmentInboundShipmentStatusChange.Factory

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Test
    fun `factory can create and round-trip a vendor-history entry`() {
        val recordedAt = Instant.parse("2026-07-10T14:30:45.123Z")

        val token = transactor.callPrimary { session ->
            val shipment = createShipment(session)
            dbFulfillmentInboundShipmentStatusChangeFactory.create(
                session = session,
                inboundShipmentToken = shipment.token,
                fromStatus = Status.ARRIVED,
                toStatus = Status.RECEIVING,
                recordedAt = recordedAt,
                vendorStatus = VENDOR_STATUS_PROCESSING,
                externalStatusId = EXTERNAL_STATUS_ID_PROCESSING,
            ).token
        }

        transactor.callPrimaryReadOnly { session ->
            val entity = session.createYawnCriteria(DbFulfillmentInboundShipmentStatusChangeTable) {
                addEq(it.token, token)
            }.uniqueResult()!!

            with(entity) {
                assertThat(this.token).isEqualTo(token)
                assertThat(fromStatus).isEqualTo(Status.ARRIVED)
                assertThat(toStatus).isEqualTo(Status.RECEIVING)
                assertThat(vendorStatus).isEqualTo(VENDOR_STATUS_PROCESSING)
                assertThat(externalStatusId).isEqualTo(EXTERNAL_STATUS_ID_PROCESSING)
                assertThat(this.recordedAt).isEqualTo(recordedAt)
                assertThat(createdAt).isNotNull()
            }
        }
    }

    @Test
    fun `unique key makes vendor-history re-ingestion idempotent`() {
        val recordedAt = Instant.parse("2026-07-10T14:30:45.123Z")

        val shipmentToken = transactor.callPrimary { session ->
            val shipment = createShipment(session)
            dbFulfillmentInboundShipmentStatusChangeFactory.create(
                session = session,
                inboundShipmentToken = shipment.token,
                toStatus = Status.RECEIVING,
                recordedAt = recordedAt,
                externalStatusId = EXTERNAL_STATUS_ID_PROCESSING,
            )
            shipment.token
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                dbFulfillmentInboundShipmentStatusChangeFactory.create(
                    session = session,
                    inboundShipmentToken = shipmentToken,
                    toStatus = Status.RECEIVING,
                    recordedAt = recordedAt,
                    externalStatusId = EXTERNAL_STATUS_ID_PROCESSING,
                )
            }
        }.isInstanceOf(PersistenceException::class.java)
            .hasCauseInstanceOf(ConstraintViolationException::class.java)
    }

    @Test
    fun `entries that differ only at millisecond precision are distinct in the unique key`() {
        val first = Instant.parse("2026-07-10T14:30:45.123Z")
        val second = Instant.parse("2026-07-10T14:30:45.124Z")

        val shipmentToken = transactor.callPrimary { session ->
            val shipment = createShipment(session)
            listOf(first, second).forEach { recordedAt ->
                dbFulfillmentInboundShipmentStatusChangeFactory.create(
                    session = session,
                    inboundShipmentToken = shipment.token,
                    toStatus = Status.RECEIVING,
                    recordedAt = recordedAt,
                    externalStatusId = EXTERNAL_STATUS_ID_PROCESSING,
                )
            }
            shipment.token
        }

        assertThat(listChanges(shipmentToken).map { it.recordedAt }).containsExactly(first, second)
    }

    @Test
    fun `the same vendor status code can repeat at different recorded_at timestamps`() {
        // Real WROs repeat status-type codes across hub-arrival waves.
        val firstWave = Instant.parse("2026-07-10T14:30:45Z")
        val secondWave = Instant.parse("2026-07-10T20:30:45Z")

        val shipmentToken = transactor.callPrimary { session ->
            val shipment = createShipment(session)
            listOf(firstWave, secondWave).forEach { recordedAt ->
                dbFulfillmentInboundShipmentStatusChangeFactory.create(
                    session = session,
                    inboundShipmentToken = shipment.token,
                    fromStatus = Status.RECEIVING,
                    toStatus = Status.RECEIVING,
                    recordedAt = recordedAt,
                    externalStatusId = EXTERNAL_STATUS_ID_PROCESSING,
                )
            }
            shipment.token
        }

        val entries = listChanges(shipmentToken)
        assertThat(entries).hasSize(2)
        assertThat(entries.map { it.externalStatusId }).containsExactly(
            EXTERNAL_STATUS_ID_PROCESSING,
            EXTERNAL_STATUS_ID_PROCESSING,
        )
    }

    @Test
    fun `webhook-derived rows with a null external status id coexist at the DB level`() {
        val recordedAt = Instant.parse("2026-07-10T14:30:45Z")

        val shipmentToken = transactor.callPrimary { session ->
            val shipment = createShipment(session)
            repeat(2) {
                dbFulfillmentInboundShipmentStatusChangeFactory.create(
                    session = session,
                    inboundShipmentToken = shipment.token,
                    toStatus = Status.AWAITING,
                    recordedAt = recordedAt,
                )
            }
            shipment.token
        }

        // The unique key treats NULL external_status_id as distinct in the unique key, so the DB does not
        // dedupe webhook-derived rows; the service layer owns webhook dedupe.
        val entries = listChanges(shipmentToken)
        assertThat(entries).hasSize(2)
        assertThat(entries.map { it.externalStatusId }).containsExactly(null, null)
    }

    @Test
    fun `entries for one shipment can be listed in recorded_at order`() {
        val base = Instant.parse("2026-07-10T09:00:00Z")
        val transitions = listOf(
            Transition(null, Status.DRAFT, null),
            Transition(Status.DRAFT, Status.SUBMITTED, null),
            Transition(Status.SUBMITTED, Status.AWAITING, EXTERNAL_STATUS_ID_AWAITING),
            Transition(Status.AWAITING, Status.ARRIVED, EXTERNAL_STATUS_ID_ARRIVED),
            Transition(Status.ARRIVED, Status.RECEIVING, EXTERNAL_STATUS_ID_PROCESSING),
            Transition(Status.RECEIVING, Status.COMPLETED_WITHOUT_DISCREPANCIES, EXTERNAL_STATUS_ID_COMPLETED),
        )

        val shipmentToken = transactor.callPrimary { session ->
            val shipment = createShipment(session)
            for ((index, transition) in transitions.withIndex()) {
                dbFulfillmentInboundShipmentStatusChangeFactory.create(
                    session = session,
                    inboundShipmentToken = shipment.token,
                    fromStatus = transition.fromStatus,
                    toStatus = transition.toStatus,
                    recordedAt = base.plusSeconds(index.toLong() * 60),
                    externalStatusId = transition.externalStatusId,
                )
            }
            shipment.token
        }

        val entries = listChanges(shipmentToken)
        assertThat(entries.map { it.toStatus }).containsExactly(
            Status.DRAFT,
            Status.SUBMITTED,
            Status.AWAITING,
            Status.ARRIVED,
            Status.RECEIVING,
            Status.COMPLETED_WITHOUT_DISCREPANCIES,
        )
        assertThat(entries.map { it.fromStatus }).containsExactly(
            null,
            Status.DRAFT,
            Status.SUBMITTED,
            Status.AWAITING,
            Status.ARRIVED,
            Status.RECEIVING,
        )
    }

    private fun listChanges(
        shipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
    ): List<DbFulfillmentInboundShipmentStatusChange> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbFulfillmentInboundShipmentStatusChangeTable) {
                addEq(it.inboundShipmentToken, shipmentToken)
                orderAsc(it.recordedAt)
            }.list()
        }
    }

    private fun createShipment(session: WriteSession): DbFulfillmentInboundShipment {
        return dbFulfillmentInboundShipmentFactory.create(
            session = session,
            brandToken = Token.generate<BRAND>(),
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            status = Status.DRAFT,
            packageType = PackageType.BOX,
            packagingStrategy = PackagingStrategy.MULTIPLE_SKUS_PER_CONTAINER,
            createdVia = CreatedVia.BRAND_PORTAL,
        )
    }

    private data class Transition(
        val fromStatus: Status?,
        val toStatus: Status,
        val externalStatusId: String?,
    )
}
