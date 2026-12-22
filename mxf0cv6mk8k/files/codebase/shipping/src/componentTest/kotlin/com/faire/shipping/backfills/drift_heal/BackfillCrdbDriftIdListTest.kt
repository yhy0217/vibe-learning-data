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
import com.faire.persistence.TestDualDbCockroachDbModule
import com.faire.persistence.TransactorRouterModule
import com.faire.persistence.drift_heal.BackfillCrdbDriftIdList
import com.faire.persistence.drift_heal.DriftHealBackfillMetric.Action
import com.faire.persistence.drift_heal.DriftHealIdListParameters
import com.faire.persistence.drift_heal.DriftHealModule
import com.faire.shipments.DbUpsDapCarrierAccountBlackListAddress
import com.faire.shipping.backfills.drift_heal.DriftHealBlacklistTestFixture.Companion.HealEntitiesModule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val FILE_NAME =
    "${DriftHealShippingService.NAME}-target-drift-20260909134600-ups_dap_carrier_account_blacklist_addresses.csv"

/**
 * Wiring smoke test with shipping's config and a real shipping table. Backfill behavior is covered
 * in core by `DriftHealIdListBackfillComponentTest` and `DriftHealApplierComponentTest`.
 */
@TagProductArea(ProductArea.SHIPPING)
internal class BackfillCrdbDriftIdListTest {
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
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var env: Env

    @Test
    fun `wet run inserts a MySQL blacklist row that is missing on CRDB`() {
        healFixture.ensureEmptyCrdbBlacklistTable()
        val saved = healFixture.insertMysqlBlacklist()
        s3Client.put(
            bucketName = S3Buckets.getDataScienceBucket(env),
            fileName = FILE_NAME,
            content = "${saved.id.id}.0",
        )

        backfila.runBackfill<
            BackfillCrdbDriftIdList,
            DriftHealIdListParameters,
            >(
            params = DriftHealIdListParameters(csvFileName = FILE_NAME),
            dryRun = false,
        )

        val healed = healFixture.readCrdb { session ->
            session.get(DbUpsDapCarrierAccountBlackListAddress::class.java, saved.id)!!
        }
        with(healed) {
            assertThat(id).isEqualTo(saved.id)
            assertThat(version).isEqualTo(saved.version)
            assertThat(brandToken).isEqualTo(saved.brandToken)
            assertThat(addressToken).isEqualTo(saved.addressToken)
            assertThat(failureReason).isEqualTo(saved.failureReason)
            assertThat(lastFailureMessage).isEqualTo(saved.lastFailureMessage)
        }
        healFixture.assertBackfillMetric(Action.INSERT, 1)
    }
}
