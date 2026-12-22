package com.faire.shipping.backfills.drift_heal

import com.faire.backfila.client.FakeFaireBackfilaModule
import com.faire.common.Token
import com.faire.common.mapToSet
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.DatabaseSelector.Companion.ActionScopeManager
import com.faire.persistence.DatabaseSelectorModule
import com.faire.persistence.DatabaseType
import com.faire.persistence.DbEntity
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.GerColumnMappingGuard
import com.faire.persistence.Id
import com.faire.persistence.MySqlReadWrite
import com.faire.persistence.TestDualDbCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.TransactorRouterModule
import com.faire.persistence.drift_heal.DriftHealApplier
import com.faire.persistence.drift_heal.DriftHealBackfillMetric
import com.faire.persistence.drift_heal.DriftHealBackfillMetric.Action
import com.faire.persistence.drift_heal.DriftHealDirection
import com.faire.persistence.drift_heal.DriftHealEntityMapping
import com.faire.persistence.drift_heal.DriftHealModule
import com.faire.persistence.drift_heal.DriftHealRoutingConfig
import com.faire.shipments.DbBrandShippingAddressUpsDapCarrierAccount
import com.faire.shipments.DbScheduledPickup
import com.faire.shipments.DbScheduledPickupShipment
import com.faire.shipments.DbShipWithFaireMarginDiscount
import com.faire.shipments.DbShipmentDocument
import com.faire.shipments.DbShipmentDocumentBatch
import com.faire.shipments.DbShipmentDocumentUpload
import com.faire.shipments.DbShipmentInsurance
import com.faire.shipments.DbShipmentInsurancePurchaseAttempt
import com.faire.shipments.DbShipmentIssue
import com.faire.shipments.DbShipmentPhysicalMeasurements
import com.faire.shipments.DbShipmentTrackingValidity
import com.faire.shipments.DbUpsDapCarrierAccountBlackListAddress
import com.faire.shipments.ShippingMigratingEntitiesModule
import com.faire.shipments.backend_views.DbShippingShipmentView
import com.faire.shipping.backfills.drift_heal.DriftHealBlacklistTestFixture.Companion.HealEntitiesModule
import com.faire.shipping.persistence.ShippingEntitiesModule
import com.faire.shipping.persistence.entities.DbEasyPostShipment
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingPhysicalMeasurements
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.vendor.easypost.DbEasyPostEndShipper
import com.google.inject.spi.Elements
import com.google.inject.spi.InstanceBinding
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.engine.spi.SessionFactoryImplementor
import org.hibernate.jdbc.ReturningWork
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.Rule
import org.junit.Test
import java.sql.Timestamp
import java.util.Calendar
import java.util.TimeZone

private const val CREATE_CRDB_SHIPMENTS = """
CREATE TABLE IF NOT EXISTS shipments (
  id INT8 NOT NULL,
  token VARCHAR(32) NOT NULL,
  provider VARCHAR(100) NULL,
  brand_provided_shipping_provider_name VARCHAR(255) NULL,
  tracking_code VARCHAR(255) NULL,
  tracking_code_updated_at TIMESTAMP(0) NULL,
  shipping_label_url STRING NULL,
  cost_cents INT8 NOT NULL DEFAULT 0,
  retailer_currency VARCHAR(3) NOT NULL DEFAULT 'USD',
  in_transit_at TIMESTAMP(0) NULL,
  in_transit_detected_at TIMESTAMP(0) NULL,
  delivered_at TIMESTAMP(0) NULL,
  hand_delivered BOOL NOT NULL DEFAULT FALSE,
  pickup_requested BOOL NOT NULL DEFAULT FALSE,
  return_processed_at TIMESTAMP(0) NULL,
  returned_at TIMESTAMP(0) NULL,
  version INT8 NOT NULL DEFAULT 0,
  created_at TIMESTAMP(0) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP(0) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  delivery_eta_at TIMESTAMP(0) NULL,
  failed_at TIMESTAMP(0) NULL,
  tracking_status VARCHAR(50) NULL,
  outgoing_cost_cents INT8 NULL,
  outgoing_cost_brand_minor INT8 NULL,
  covered_cost_shown_brand_minor INT8 NOT NULL DEFAULT 0,
  brand_currency VARCHAR(3) NULL,
  send_reminders BOOL NOT NULL DEFAULT TRUE,
  easy_post_shipment_id VARCHAR(36) NULL,
  return_order_id INT8 NULL,
  easy_post_tracker_id VARCHAR(36) NULL,
  easy_post_tracker STRING NULL,
  easy_post_tracker_creation_failed_at TIMESTAMP(0) NULL,
  faire_cost_cents INT8 NULL,
  faire_cost_brand_minor INT8 NULL,
  service VARCHAR(100) NULL,
  delivery_confirmation VARCHAR(50) NULL,
  incoterm VARCHAR(12) NULL,
  duty_payer VARCHAR(64) NULL,
  shipping_label_printing_preference VARCHAR(50) NULL,
  easy_post_estimated_retail_rate_cents INT8 NULL,
  easy_post_original_retail_rate_cents INT8 NULL,
  easy_post_original_list_rate_cents INT8 NULL,
  easy_post_original_rate_cents INT8 NULL,
  easy_post_inflated_rate_cents INT8 NULL,
  is_ship_with_faire BOOL NULL DEFAULT FALSE,
  original_brand_order_id INT8 NULL,
  cancelled_at TIMESTAMP(0) NULL,
  consumer_sub_order_id INT8 NULL,
  shipping_cap_estimate_tolerance_bps INT8 NULL,
  physical_measurements_id INT8 NULL,
  is_brand_provided_tracking_code_valid BOOL NULL,
  vendor_reference VARCHAR(100) NULL,
  value_of_goods_minor INT8 NULL,
  value_of_goods_currency VARCHAR(3) NULL,
  tracker_creation_failed_at TIMESTAMP(0) NULL,
  fulfillment_method VARCHAR(50) NULL DEFAULT 'FULFILLMENT_METHOD_UNKNOWN',
  label_purchased_by VARCHAR(50) NULL DEFAULT 'LABEL_PURCHASED_BY_UNKNOWN',
  tracking_code_has_associated_shipments BOOL NULL,
  outgoing_handling_fee_brand_minor INT8 NULL,
  packaging_and_handling_fee_brand_minor INT8 NULL,
  reported_cost_brand_minor INT8 NULL,
  state VARCHAR(64) NOT NULL DEFAULT 'STATE_UNKNOWN',
  owning_entity_identifier VARCHAR(32) NULL,
  owning_entity_type VARCHAR(32) NULL DEFAULT 'OWNING_ENTITY_TYPE_UNKNOWN',
  origin_address_token VARCHAR(32) NULL,
  destination_address_token VARCHAR(32) NULL,
  normalized_tracking_code VARCHAR(255) NULL,
  pallet_count INT8 NULL,
  shipment_type VARCHAR(32) NOT NULL DEFAULT 'PARCEL',
  CONSTRAINT shipments_pkey PRIMARY KEY (id ASC),
  UNIQUE INDEX unq_token (token ASC)
)
"""
private const val CREATE_CRDB_EASY_POST_SHIPMENTS = """
CREATE TABLE IF NOT EXISTS easy_post_shipments (
  id INT8 NOT NULL,
  token VARCHAR(32) NULL,
  shipment_id VARCHAR(36) NOT NULL,
  parcel STRING NULL,
  forms STRING NULL,
  customs_info STRING NULL,
  created_at TIMESTAMP(0) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP(0) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  order_id VARCHAR(64) NULL,
  account VARCHAR(64) NOT NULL DEFAULT 'FAIRE',
  refund_status VARCHAR(20) NULL,
  source_version INT8 NOT NULL DEFAULT 0,
  version INT8 NOT NULL DEFAULT 0,
  CONSTRAINT easy_post_shipments_pkey PRIMARY KEY (id ASC),
  UNIQUE INDEX unq_shipment_id (shipment_id ASC)
)
"""
private const val DELIVER_CRDB_SHIPMENT = "UPDATE shipments SET state = 'DELIVERED', delivered_at = ? WHERE id = ?"
private const val STALE_MYSQL_SHIPMENT =
    "UPDATE shipments SET state = 'SHIPMENT_COSTS_FINALIZED', delivered_at = NULL, source_version = version " +
        "WHERE id = ?"
private const val READ_MYSQL_SHIPMENT =
    "SELECT state, delivered_at, version, source_version FROM shipments WHERE id = ?"
private val SHIPMENT_DELIVERED_AT = DateTime(2026, 10, 23, 12, 6, 30, DateTimeZone.UTC)

private val ENTITY_BY_SHIPPING_TABLE: Map<String, Class<out DbEntity>> = mapOf(
    "brand_shipping_address_ups_dap_carrier_account" to
        DbBrandShippingAddressUpsDapCarrierAccount::class.java,
    "easy_post_end_shipper" to DbEasyPostEndShipper::class.java,
    "easy_post_shipments" to DbEasyPostShipment::class.java,
    "shipments" to DbShippingShipment::class.java,
    "physical_measurements" to DbShippingPhysicalMeasurements::class.java,
    "scheduled_pickups" to DbScheduledPickup::class.java,
    "scheduled_pickup_shipments" to DbScheduledPickupShipment::class.java,
    "shipment_insurances" to DbShipmentInsurance::class.java,
    "shipment_issues" to DbShipmentIssue::class.java,
    "shipment_physical_measurements" to DbShipmentPhysicalMeasurements::class.java,
    "shipment_tracking_validations" to DbShipmentTrackingValidity::class.java,
    "ship_with_faire_margin_discounts" to DbShipWithFaireMarginDiscount::class.java,
    "shipment_trackers" to DbShipmentTracker::class.java,
    "shipment_document_batches" to DbShipmentDocumentBatch::class.java,
    "shipment_documents" to DbShipmentDocument::class.java,
    "shipment_document_uploads" to DbShipmentDocumentUpload::class.java,
    "shipment_insurance_purchase_attempts" to DbShipmentInsurancePurchaseAttempt::class.java,
    "ups_dap_carrier_account_blacklist_addresses" to
        DbUpsDapCarrierAccountBlackListAddress::class.java,
)

/**
 * Drift heal against shipping's real tables and mappings, with shipping's [DriftHealModule] config.
 * Generic row-level rules (version gate, skips, conflicts, dry run) are covered in core by
 * `DriftHealApplierComponentTest`. Keep only shipping schema, mapping, and wiring checks here.
 */
@TagProductArea(ProductArea.SHIPPING)
internal class DriftHealApplierTest {
    @get:Rule
    val rule = FairePersistenceTestRule.Builder()
        .withoutSchemaValidation()
        .withDualDatabaseMode()
        .addExtraModules(
            HealEntitiesModule,
            TestDualDbCockroachDbModule(),
            TransactorRouterModule(
                defaultDatabaseType = DatabaseType.MYSQL,
            ),
            DatabaseSelectorModule(),
            TestJobPublisherModule(),
            FakeFaireBackfilaModule,
            DriftHealModule(DriftHealShippingService.CONFIG),
        )
        .build()

    @Inject
    private lateinit var applier: DriftHealApplier

    @Inject
    private lateinit var healFixture: DriftHealBlacklistTestFixture

    @Inject
    @MySqlReadWrite
    private lateinit var mysqlTransactor: Transactor

    @Inject
    @CrdbReadWrite
    private lateinit var crdbTransactor: Transactor

    @Inject
    private lateinit var shipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var databaseSelectorActionScopeManager: ActionScopeManager

    @Test
    fun `resolves every shipping drift heal table from Hibernate`() {
        data class Resolved(
            val table: String,
            val entityClass: Class<out DbEntity>,
            val identifierJavaType: Class<*>,
            val expectedClass: Class<out DbEntity>,
        )

        val resolved = mysqlTransactor.callPrimaryReadOnly { session ->
            ENTITY_BY_SHIPPING_TABLE.map { (table, expectedClass) ->
                val healEntity = DriftHealEntityMapping.resolve(session, table)
                Resolved(table, healEntity.entityClass, healEntity.identifierJavaType, expectedClass)
            }
        }
        for (result in resolved) {
            assertThat(result.entityClass).isEqualTo(result.expectedClass)
            val isToken = Token::class.java.isAssignableFrom(result.identifierJavaType)
            val isId = Id::class.java.isAssignableFrom(result.identifierJavaType)
            assertThat(isToken || isId).isTrue()
        }
        val productionEntityClasses = Elements.getElements(
            ShippingEntitiesModule,
            ShippingMigratingEntitiesModule,
        )
            .filterIsInstance<InstanceBinding<*>>()
            .mapToSet { it.instance }
        assertThat(productionEntityClasses).containsAll(resolved.map { it.entityClass })
        val shipmentsClass = resolved.single { it.expectedClass == DbShippingShipment::class.java }.entityClass
        assertThat(shipmentsClass).isEqualTo(DbShippingShipment::class.java)
        assertThat(shipmentsClass).isNotEqualTo(DbShippingShipmentView::class.java)
    }

    @Test
    fun `GerColumnMappingGuard finds no violations across every shipping drift heal table's entity`() {
        val (entityClasses, sessionFactory) = mysqlTransactor.callPrimaryReadOnly { session ->
            val entityClasses = ENTITY_BY_SHIPPING_TABLE.keys.map { table ->
                DriftHealEntityMapping.resolve(session, table).entityClass
            }
            entityClasses to session.hibernateSession().sessionFactory as SessionFactoryImplementor
        }

        assertThat(GerColumnMappingGuard.findViolations(sessionFactory, entityClasses)).isEmpty()
    }

    @Test
    fun `stale equal-version MySQL shipment takes the delivered CRDB row only with overwriteEqualVersions`() {
        ensureEmptyCrdbTable(CREATE_CRDB_SHIPMENTS, "shipments")
        ensureEmptyCrdbTable(CREATE_CRDB_EASY_POST_SHIPMENTS, "easy_post_shipments")
        val shipment = mysqlTransactor.callPrimary { session -> shipmentFactory.create(session = session) }
        applier.apply(
            direction = DriftHealDirection.MYSQL_TO_CRDB,
            table = "shipments",
            primaryKeys = listOf(shipment.id),
            dryRun = false,
        )
        updateShipment(crdbTransactor, DELIVER_CRDB_SHIPMENT, shipment.id.id, deliveredAt = SHIPMENT_DELIVERED_AT)
        updateShipment(mysqlTransactor, STALE_MYSQL_SHIPMENT, shipment.id.id)
        val staleVersion = mysqlShipment(shipment.id.id).version

        applier.apply(
            direction = DriftHealDirection.CRDB_TO_MYSQL,
            table = "shipments",
            primaryKeys = listOf(shipment.id),
            dryRun = false,
        )
        assertThat(mysqlShipment(shipment.id.id).state).isEqualTo("SHIPMENT_COSTS_FINALIZED")
        assertMetric("shipments", Action.SKIP_STALE, 1, targetDb = DatabaseType.MYSQL)

        applier.apply(
            direction = DriftHealDirection.CRDB_TO_MYSQL,
            table = "shipments",
            primaryKeys = listOf(shipment.id),
            dryRun = false,
            overwriteEqualVersions = true,
        )
        with(mysqlShipment(shipment.id.id)) {
            assertThat(state).isEqualTo("DELIVERED")
            assertThat(deliveredAtMillis).isEqualTo(SHIPMENT_DELIVERED_AT.millis)
            assertThat(version).isEqualTo(staleVersion)
            assertThat(sourceVersion).isEqualTo(staleVersion)
        }
        assertMetric("shipments", Action.OVERWRITE_EQUAL, 1, targetDb = DatabaseType.MYSQL)
    }

    @Test
    fun `shipment missing on MySQL is inserted from CRDB with source_version set from version`() {
        ensureEmptyCrdbTable(CREATE_CRDB_SHIPMENTS, "shipments")
        ensureEmptyCrdbTable(CREATE_CRDB_EASY_POST_SHIPMENTS, "easy_post_shipments")
        val shipment = databaseSelectorActionScopeManager.withDatabase(
            db = DatabaseType.CRDB,
            config = DriftHealRoutingConfig,
        ) {
            crdbTransactor.callPrimary { session -> shipmentFactory.create(session = session) }
        }
        updateShipment(crdbTransactor, DELIVER_CRDB_SHIPMENT, shipment.id.id, deliveredAt = SHIPMENT_DELIVERED_AT)
        val crdbVersion = healFixture.readCrdb { session ->
            session.get(DbShippingShipment::class.java, shipment.id)!!.version
        }
        assertThat(
            mysqlTransactor.callPrimaryReadOnly { session -> session.get(DbShippingShipment::class.java, shipment.id) },
        ).isNull()

        applier.apply(
            direction = DriftHealDirection.CRDB_TO_MYSQL,
            table = "shipments",
            primaryKeys = listOf(shipment.id),
            dryRun = false,
        )

        with(mysqlShipment(shipment.id.id)) {
            assertThat(state).isEqualTo("DELIVERED")
            assertThat(deliveredAtMillis).isEqualTo(SHIPMENT_DELIVERED_AT.millis)
            assertThat(version).isEqualTo(crdbVersion)
            assertThat(sourceVersion).isEqualTo(crdbVersion)
        }
        assertMetric("shipments", Action.INSERT, 1, targetDb = DatabaseType.MYSQL)
    }

    private fun ensureEmptyCrdbTable(createTable: String, table: String) {
        crdbTransactor.callPrimary { session ->
            session.doWork(
                ReturningWork { connection ->
                    connection.createStatement().use { statement ->
                        statement.execute(createTable)
                        statement.execute("TRUNCATE TABLE $table")
                    }
                },
            )
        }
    }

    private fun updateShipment(transactor: Transactor, sql: String, id: Long, deliveredAt: DateTime? = null) {
        transactor.callPrimary { session ->
            session.doWork(
                ReturningWork { connection ->
                    connection.prepareStatement(sql).use { statement ->
                        var index = 1
                        if (deliveredAt != null) {
                            statement.setTimestamp(index++, Timestamp(deliveredAt.millis), utcCalendar())
                        }
                        statement.setLong(index, id)
                        check(statement.executeUpdate() == 1)
                    }
                },
            )
        }
    }

    private fun mysqlShipment(id: Long): MysqlShipmentState = mysqlTransactor.callPrimaryReadOnly { session ->
        session.doWork(
            ReturningWork { connection ->
                connection.prepareStatement(READ_MYSQL_SHIPMENT).use { statement ->
                    statement.setLong(1, id)
                    statement.executeQuery().use { resultSet ->
                        check(resultSet.next())
                        MysqlShipmentState(
                            state = resultSet.getString("state"),
                            deliveredAtMillis = resultSet.getTimestamp("delivered_at", utcCalendar())?.time,
                            version = resultSet.getLong("version"),
                            sourceVersion = resultSet.getLong("source_version"),
                        )
                    }
                }
            },
        )
    }

    private fun utcCalendar(): Calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"))

    private data class MysqlShipmentState(
        val state: String,
        val deliveredAtMillis: Long?,
        val version: Long,
        val sourceVersion: Long,
    )

    private fun assertMetric(
        table: String,
        action: Action,
        count: Int,
        targetDb: DatabaseType = DatabaseType.CRDB,
    ) {
        assertThatMetric(DriftHealBackfillMetric)
            .withLabels(
                DriftHealBackfillMetric.Labels.REQUESTING_SERVICE withValue DriftHealShippingService.NAME,
                DriftHealBackfillMetric.Labels.TABLE withValue table,
                DriftHealBackfillMetric.Labels.TARGET_DB withValue targetDb,
                DriftHealBackfillMetric.Labels.ACTION withValue action,
            )
            .hasCountOf(count)
    }
}
