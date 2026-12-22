package com.faire.carts.issues.auto_resolution

import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.syncjobs.configs.DbSyncConfig
import com.faire.syncjobs.configs.SyncConfigQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Duration

@Singleton
internal class TestAutoResolutionTaskConfigWriter @Inject constructor(
    private val clock: TestClock,
    private val transactor: Transactor,
) {
    fun createSyncConfig() {
        // Initially, we set the job run interval to the task run delay to ensure all jobs are processed immediately.
        transactor.callPrimary { session ->
            val dbSyncConfig = DbSyncConfig(
                syncConfig = AutoResolutionSyncConfig,
                jobRunIntervalSeconds = AutoResolutionSyncConfig.taskRunDelay.standardSeconds,
                now = clock.currentDateTime(),
            )

            session.save(dbSyncConfig)
        }
    }

    fun overrideJobRunInterval(duration: Duration) {
        transactor.callPrimary { session ->
            val dbSyncConfig = SyncConfigQueries.fetch(session, AutoResolutionSyncConfig)
            dbSyncConfig.jobRunIntervalSeconds = duration.standardSeconds
            session.update(dbSyncConfig)
        }
    }
}
