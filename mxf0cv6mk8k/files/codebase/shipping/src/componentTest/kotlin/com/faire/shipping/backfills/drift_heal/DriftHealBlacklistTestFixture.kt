package com.faire.shipping.backfills.drift_heal

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.DatabaseSelector.Companion.ActionScopeManager
import com.faire.persistence.DatabaseType
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.MySqlReadWrite
import com.faire.persistence.Transactor
import com.faire.persistence.drift_heal.DriftHealBackfillMetric
import com.faire.persistence.drift_heal.DriftHealRoutingConfig
import com.faire.persistence.inject.AbstractEntitiesModule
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
import com.faire.shipments.DbThirdPartyBillingAccountNumber
import com.faire.shipments.DbUpsDapCarrierAccountBlackListAddress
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
import com.faire.vendor.easypost.DbEasyPostEndShipper
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException
import jakarta.inject.Inject
import org.hibernate.jdbc.ReturningWork
import kotlin.reflect.KClass

internal class DriftHealBlacklistTestFixture @Inject constructor(
    private val blacklistFactory: DbUpsDapCarrierAccountBlackListAddress.Factory,
    @MySqlReadWrite private val mysqlTransactor: Transactor,
    @CrdbReadWrite private val crdbTransactor: Transactor,
    private val databaseSelectorActionScopeManager: ActionScopeManager,
) {
    fun <T> readCrdb(block: KReadOnlySessionCall<T>): T {
        return databaseSelectorActionScopeManager.withDatabase(
            db = DatabaseType.CRDB,
            config = DriftHealRoutingConfig,
        ) {
            crdbTransactor.callPrimaryReadOnly(block = block)
        }
    }

    fun insertMysqlBlacklist(): MysqlBlacklistRow {
        return mysqlTransactor.callPrimary { session ->
            val entity = blacklistFactory.create(
                session = session,
                brandToken = Token.generate<BRAND>(),
                addressToken = Token.generate<ADDRESS>(),
                failureReason = EasyPostShipmentServiceException.Type.UPS_DAP_MISSING_OR_INVALID_BILLING_ADDRESS,
                lastFailureMessage = LAST_FAILURE_MESSAGE,
            )
            MysqlBlacklistRow(
                id = entity.id,
                version = entity.version,
                brandToken = entity.brandToken,
                addressToken = entity.addressToken,
                failureReason = entity.failureReason,
                lastFailureMessage = entity.lastFailureMessage,
            )
        }
    }

    fun ensureEmptyCrdbBlacklistTable() {
        crdbTransactor.callPrimary { session ->
            session.doWork(
                ReturningWork { connection ->
                    connection.createStatement().use { statement ->
                        statement.execute(CREATE_CRDB_BLACKLIST_TABLE)
                        statement.execute("TRUNCATE TABLE $TABLE")
                    }
                },
            )
        }
    }

    fun assertBackfillMetric(
        action: DriftHealBackfillMetric.Action,
        count: Int,
        targetDb: DatabaseType = DatabaseType.CRDB,
    ) {
        assertThatMetric(DriftHealBackfillMetric)
            .withLabels(
                DriftHealBackfillMetric.Labels.REQUESTING_SERVICE withValue DriftHealShippingService.NAME,
                DriftHealBackfillMetric.Labels.TABLE withValue TABLE,
                DriftHealBackfillMetric.Labels.TARGET_DB withValue targetDb,
                DriftHealBackfillMetric.Labels.ACTION withValue action,
            )
            .hasCountOf(count)
    }

    data class MysqlBlacklistRow(
        val id: Id<DbUpsDapCarrierAccountBlackListAddress>,
        val version: Long,
        val brandToken: Token<BRAND>,
        val addressToken: Token<ADDRESS>,
        val failureReason: EasyPostShipmentServiceException.Type,
        val lastFailureMessage: String,
    )

    companion object {
        val TABLE = "ups_dap_carrier_account_blacklist_addresses"
        const val LAST_FAILURE_MESSAGE = "Unable to purchase UPS DAP label for this address"
        const val CREATE_CRDB_BLACKLIST_TABLE = """
CREATE TABLE IF NOT EXISTS ups_dap_carrier_account_blacklist_addresses (
  id INT8 NOT NULL,
  version INT8 NOT NULL DEFAULT 0,
  brand_token VARCHAR(32) NOT NULL,
  address_token VARCHAR(32) NOT NULL,
  failure_reason VARCHAR(100) NOT NULL,
  last_failure_message VARCHAR(1024) NOT NULL,
  created_at TIMESTAMP(0) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP(0) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  deleted_at TIMESTAMP(0) NULL,
  CONSTRAINT ups_dap_carrier_account_blacklist_addresses_pkey PRIMARY KEY (id ASC),
  UNIQUE INDEX unq_brand_token__address_token (brand_token ASC, address_token ASC)
)
"""

        object HealEntitiesModule : AbstractEntitiesModule() {
            override val entities: Set<KClass<out DbEntity>> = setOf(
                DbUpsDapCarrierAccountBlackListAddress::class,
                DbBrandShippingAddressUpsDapCarrierAccount::class,
                DbEasyPostEndShipper::class,
                DbEasyPostShipment::class,
                DbShippingShipment::class,
                DbShippingShipmentView::class,
                DbShippingPhysicalMeasurements::class,
                DbScheduledPickup::class,
                DbScheduledPickupShipment::class,
                DbMonolithReplicatedShipment::class,
                DbMigratingShippingAddressView::class,
                DbMigratingShippingAddressViewById::class,
                DbShippingRetailerViewById::class,
                DbMigratingShippingBrandViewById::class,
                DbShipmentInsurance::class,
                DbShipmentInsurancePurchaseAttempt::class,
                DbShipmentIssue::class,
                DbShipmentPhysicalMeasurements::class,
                DbShipmentTracker::class,
                DbShipmentTrackingValidity::class,
                DbShipWithFaireMarginDiscount::class,
                DbShipmentDocumentBatch::class,
                DbShipmentDocument::class,
                DbShipmentDocumentUpload::class,
                DbThirdPartyBillingAccountNumber::class,
            )
        }
    }
}
