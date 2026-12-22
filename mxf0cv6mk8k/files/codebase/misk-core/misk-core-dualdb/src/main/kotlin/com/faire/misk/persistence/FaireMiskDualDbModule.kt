package com.faire.misk.persistence

import com.faire.core.env.ConfigVars
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.DatabaseType
import com.faire.persistence.GerMigrationConfigurationInstall
import com.faire.persistence.TransactorRouterModule
import com.faire.persistence.gerMigrationConfigurationInstallModule

/**
 * Misk-level module that installs both MySQL and CockroachDB for dual-database services.
 *
 * Wires a [com.faire.persistence.TransactorRouter] that delegates [com.faire.persistence.Transactor]
 * calls to either database based on the action-scoped [com.faire.persistence.DatabaseSelector],
 * with [defaultDatabaseType] as the fallback when called outside an action scope.
 *
 * Callers must also install [com.faire.persistence.DatabaseSelectorModule] in their service
 * common module (or equivalent) so routing has a configured selector.
 *
 * @param migrationResourcePath Flyway classpath location for the service's CockroachDB migrations,
 *   or null to skip applying those migrations.
 *   Scopes migrations to the service schema and avoids Flyway picking up unrelated migration
 *   directories (e.g. monolith MySQL migrations) and running them against CockroachDB.
 * @param mysqlMigrationResourcePath Flyway classpath location for the service's MySQL migrations, or null
 *   to skip applying them. Leave null for services whose MySQL is the monolith's (e.g. shipping, brands);
 *   set it for services that own their MySQL schema (e.g. crm).
 * @param configVars Resolves each [gerMigrationConfigurations] entry's GER mode at install time.
 *   Callers must pass the instance they already have (typically their own `configVars` constructor
 *   param) rather than a fresh [com.faire.core.env.SystemVars], so install-time resolution and any
 *   test overrides agree on the same underlying values.
 * @param defaultDatabaseType The database type used by [com.faire.persistence.TransactorRouter] when
 *   called outside an action scope (e.g. from background jobs or startup code).
 * @param gerMigrationConfigurations Per-configuration GER install specs. The listener is always
 *   installed (so CER immediate-publish keeps working even before GER is turned on); a queue (and
 *   optional consumer) is installed per configuration where
 *   [com.faire.persistence.ServiceMigrationConfiguration.gerPublishingEnabled] or
 *   [com.faire.persistence.ServiceMigrationConfiguration.gerConsumerEnabled] is true, via
 *   [gerMigrationConfigurationInstallModule]. Each enabled configuration must override
 *   [com.faire.persistence.ServiceMigrationConfiguration.gerReplicationJobType] with a distinct
 *   [com.faire.persistence.GerReplicationJobType].
 * @param installReadValidator when true, install [com.faire.persistence.MigratingEntityReadValidatorModule].
 *   Services typically derive this from [com.faire.persistence.MigratingEntityValidatorConfigKey.ENABLE_MIGRATING_ENTITY_READ_VALIDATOR].
 */
class FaireMiskDualDbModule(
    private val migrationResourcePath: String?,
    private val configVars: ConfigVars,
    private val mysqlMigrationResourcePath: String? = null,
    private val defaultDatabaseType: DatabaseType = DatabaseType.MYSQL,
    private val gerMigrationConfigurations: List<GerMigrationConfigurationInstall> = listOf(),
    private val installReadValidator: Boolean = false,
) : KAbstractModule() {
    override fun configure() {
        install(
            FaireMiskMySqlPersistenceModule(
                baseModuleMode = MySqlBaseModuleMode.INFRA_ONLY,
                migrationResourcePath = mysqlMigrationResourcePath,
            ),
        )
        install(
            CockroachDbPersistenceModule(
                installTransactor = false,
                migrationResourcePath = migrationResourcePath,
            ),
        )

        install(
            TransactorRouterModule(
                defaultDatabaseType = defaultDatabaseType,
                installReadValidator = installReadValidator,
            ),
        )

        install(gerMigrationConfigurationInstallModule(gerMigrationConfigurations, configVars))

        install(DatabaseStartupModule())
        install(DatabaseServiceShellModule())
    }
}
