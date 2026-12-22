package com.faire.misk.persistence

import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.MigrationsModule.Companion.DEFAULT_MIGRATION_RESOURCE_PATH

class CockroachDbModule(
    /**
     * Flyway classpath location for this service's CockroachDB migrations, or null to skip migrations.
     *
     * Normally, we always want to run migrations. Pass null to skip applying them.
     */
    private val migrationResourcePath: String? = DEFAULT_MIGRATION_RESOURCE_PATH,
    /**
     * Normally, this should not be false. We are temporarily giving this option to make the rollout
     * of CockroachDB in the Inference service safer. We want to be able to read and write features
     * in inference-worker, but ensure that if Cockroach goes down that the inference-web readiness
     * checks don't start failing.
     */
    private val installDatabaseHealthCheck: Boolean = true,
) : KAbstractModule() {
    override fun configure() {
        install(CockroachDbPersistenceModule(migrationResourcePath = migrationResourcePath))
        install(DatabaseStartupModule())
        install(DatabaseServiceShellModule(installDatabaseHealthCheck = installDatabaseHealthCheck))
    }
}
