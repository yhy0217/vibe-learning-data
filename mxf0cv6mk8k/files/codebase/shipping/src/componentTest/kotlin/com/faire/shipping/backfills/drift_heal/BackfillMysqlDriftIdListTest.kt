package com.faire.shipping.backfills.drift_heal

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.FakeFaireBackfilaModule
import com.faire.backfila.client.runBackfill
import com.faire.core.env.Env
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.DatabaseSelectorModule
import com.faire.persistence.DatabaseType
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.MySqlReadWrite
import com.faire.persistence.TestDualDbCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.TransactorRouterModule
import com.faire.persistence.drift_heal.BackfillMysqlDriftIdList
import com.faire.persistence.drift_heal.DriftHealApplier
import com.faire.persistence.drift_heal.DriftHealBackfillMetric.Action
import com.faire.persistence.drift_heal.DriftHealDirection
import com.faire.persistence.drift_heal.DriftHealIdListParameters
import com.faire.persistence.drift_heal.DriftHealModule
import com.faire.shipments.DbUpsDapCarrierAccountBlackListAddress
import com.faire.shipping.backfills.drift_heal.DriftHealBlacklistTestFixture.Companion.HealEntitiesModule
import com.faire.shipping.backfills.drift_heal.DriftHealBlacklistTestFixture.Companion.TABLE
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.jdbc.ReturningWork
import org.junit.Rule
import org.junit.Test

private const val SOURCE_DRIFT_FILE_NAME =
    "${DriftHealShippingService.NAME}-source-drift-20261026000000-ups_dap_carrier_account_blacklist_addresses.csv"
private const val DELETE_MYSQL_BLACKLIST = "DELETE FROM ups_dap_carrier_account_blacklist_addresses WHERE id = ?"

/**
 * Wiring smoke test with shipping's config and a real shipping table. Backfill behavior is covered
 * in core by `DriftHealIdListBackfillComponentTest` and `DriftHealApplierComponentTest`.
 */
@TagProductArea(ProductArea.SHIPPING)
internal class BackfillMysqlDriftIdListTest {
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
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var healFixture: DriftHealBlacklistTestFixture

    @Inject
    private lateinit var applier: DriftHealApplier

    @Inject
    @MySqlReadWrite
    private lateinit var mysqlTransactor: Transactor

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var env: Env

    @Test
    fun `row missing on MySQL is inserted from CRDB`() {
        healFixture.ensureEmptyCrdbBlacklistTable()
        val saved = healFixture.insertMysqlBlacklist()
        applier.apply(
            direction = DriftHealDirection.MYSQL_TO_CRDB,
            table = TABLE,
            primaryKeys = listOf(saved.id),
            dryRun = false,
        )
        deleteMysqlBlacklist(saved.id.id)
        s3Client.put(
            bucketName = S3Buckets.getDataScienceBucket(env),
            fileName = SOURCE_DRIFT_FILE_NAME,
            content = saved.id.id.toString(),
        )

        backfila.runBackfill<
            BackfillMysqlDriftIdList,
            DriftHealIdListParameters,
            >(
            params = DriftHealIdListParameters(csvFileName = SOURCE_DRIFT_FILE_NAME),
            dryRun = false,
        )

        val healed = mysqlTransactor.callPrimaryReadOnly { session ->
            session.get(DbUpsDapCarrierAccountBlackListAddress::class.java, saved.id)!!
        }
        assertThat(healed.lastFailureMessage).isEqualTo(saved.lastFailureMessage)
        assertThat(healed.version).isEqualTo(saved.version)
        healFixture.assertBackfillMetric(Action.INSERT, 1, targetDb = DatabaseType.MYSQL)
    }

    private fun deleteMysqlBlacklist(id: Long) {
        mysqlTransactor.callPrimary { session ->
            session.doWork(
                ReturningWork { connection ->
                    connection.prepareStatement(DELETE_MYSQL_BLACKLIST).use { statement ->
                        statement.setLong(1, id)
                        check(statement.executeUpdate() == 1)
                    }
                },
            )
        }
    }
}
