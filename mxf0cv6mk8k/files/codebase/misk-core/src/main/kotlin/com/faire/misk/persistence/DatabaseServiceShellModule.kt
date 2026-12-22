package com.faire.misk.persistence

import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.healthchecks.DatabaseHealthCheck
import com.faire.persistence.CapabilitiesPersistenceModule
import misk.healthchecks.HealthCheck

/**
 * Shared tail bindings for database services: capabilities, applied-migrations endpoint,
 * and optional database health check.
 *
 * Installed by [FaireMiskMysqlModule], [FaireMiskDualDbModule], and [CockroachDbModule].
 */
class DatabaseServiceShellModule(
    /**
     * When false, [DatabaseHealthCheck] is not bound. Used by [CockroachDbModule] during rollout
     * so CRDB outages do not fail readiness on pods that do not depend on CRDB.
     */
    private val installDatabaseHealthCheck: Boolean = true,
) : KAbstractModule() {
    override fun configure() {
        install(CapabilitiesPersistenceModule)
        install(FaireMiskAppliedMigrationsModule())

        if (installDatabaseHealthCheck) {
            multibind<HealthCheck>().to<DatabaseHealthCheck>()
        }
    }
}
