package com.faire.shipping.backfills.drift_heal

import app.cash.backfila.client.spi.parametersToBytes
import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.FakeFaireBackfilaModule
import com.faire.backfila.client.runBackfill
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DatabaseSelectorModule
import com.faire.persistence.DatabaseType
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Id
import com.faire.persistence.TestDualDbCockroachDbModule
import com.faire.persistence.TransactorRouterModule
import com.faire.persistence.drift_heal.BackfillDriftIds
import com.faire.persistence.drift_heal.DriftHealBackfillMetric.Action
import com.faire.persistence.drift_heal.DriftHealModule
import com.faire.shipments.DbUpsDapCarrierAccountBlackListAddress
import com.faire.shipping.backfills.drift_heal.DriftHealBlacklistTestFixture.Companion.HealEntitiesModule
import com.faire.shipping.backfills.drift_heal.DriftHealBlacklistTestFixture.Companion.TABLE
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.SHIPPING)
internal class BackfillDriftIdsTest {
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

    /** Wiring smoke test. Backfill behavior is covered in core by `BackfillDriftIdsComponentTest`. */
    @Test
    fun `wet run inserts every listed MySQL row missing on CRDB`() {
        healFixture.ensureEmptyCrdbBlacklistTable()
        val first = healFixture.insertMysqlBlacklist()
        val second = healFixture.insertMysqlBlacklist()

        runBackfill(identifiers = "${first.id.id}, ${second.id.id}")

        assertThat(existsOnCrdb(first.id)).isTrue()
        assertThat(existsOnCrdb(second.id)).isTrue()
        healFixture.assertBackfillMetric(Action.INSERT, 2)
    }

    private fun runBackfill(identifiers: String) {
        backfila.runBackfill<BackfillDriftIds>(
            dryRun = false,
            parameters = parametersToBytes(
                BackfillDriftIds.Parameters(table = TABLE, targetDb = DatabaseType.CRDB.name, identifiers = identifiers),
            ),
        )
    }

    private fun existsOnCrdb(id: Id<DbUpsDapCarrierAccountBlackListAddress>): Boolean {
        return healFixture.readCrdb { session ->
            session.get(DbUpsDapCarrierAccountBlackListAddress::class.java, id) != null
        }
    }
}
