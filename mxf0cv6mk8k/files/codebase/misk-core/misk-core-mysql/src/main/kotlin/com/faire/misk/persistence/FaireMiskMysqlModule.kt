package com.faire.misk.persistence

import com.faire.core.misk.inject.KAbstractModule
import com.faire.monitors.TableSizeMetricsModule
import com.faire.persistence.MigrationsModule.Companion.DEFAULT_MIGRATION_RESOURCE_PATH
import com.faire.persistence.MySqlTransactorModule

class FaireMiskMysqlModule(
    /**
     * Flyway classpath location for this service's MySQL migrations, or null to skip migrations.
     *
     * Normally, we always want to run migrations. But services that start out by sharing monolith's DB will need to
     * set this to null, to prevent the possibility of corrupting the schema_version table.
     */
    private val migrationResourcePath: String? = DEFAULT_MIGRATION_RESOURCE_PATH,
) : KAbstractModule() {
    override fun configure() {
        install(
            FaireMiskMySqlPersistenceModule(
                baseModuleMode = MySqlBaseModuleMode.FULL,
                migrationResourcePath = migrationResourcePath,
            ),
        )
        install(MySqlTransactorModule)
        install(TableSizeMetricsModule)
        install(DatabaseStartupModule())
        install(DatabaseServiceShellModule())
    }
}
