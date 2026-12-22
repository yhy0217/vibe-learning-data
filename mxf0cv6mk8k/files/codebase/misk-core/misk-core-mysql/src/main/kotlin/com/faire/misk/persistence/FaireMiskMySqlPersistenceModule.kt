package com.faire.misk.persistence

import com.faire.core.misk.inject.KAbstractModule
import com.faire.encryption.StringEncryptionKeyModule
import com.faire.persistence.BaseMySqlInfraModule
import com.faire.persistence.BaseMySqlModule
import com.faire.persistence.MySqlHostModule
import com.faire.persistence.MySqlQueryInterceptorsModule
import com.faire.persistence.MySqlReadOnly
import com.faire.persistence.MySqlReadWrite
import com.faire.persistence.SchemaMigrationConfiguration
import com.faire.persistence.ServiceQuerySniperModule
import com.faire.persistence.SessionFactoryLifecycleModule
import com.google.inject.Key
import com.google.inject.name.Names
import org.hibernate.SessionFactory
import javax.sql.DataSource

/**
 * Shared MySQL persistence wiring for [FaireMiskMysqlModule] and [FaireMiskDualDbModule].
 *
 * Does not install a transactor, capabilities, health checks, or startup lifecycle.
 */
class FaireMiskMySqlPersistenceModule(
    private val baseModuleMode: MySqlBaseModuleMode = MySqlBaseModuleMode.FULL,
    private val migrationResourcePath: String?,
) : KAbstractModule() {
    override fun configure() {
        // Services with Hibernate persistence may read/write encrypted columns, so provide the
        // string-encryption-key here rather than unconditionally in FaireMiskServiceModule.
        install(StringEncryptionKeyModule)

        val migrationDataSourceName = when (baseModuleMode) {
            MySqlBaseModuleMode.FULL -> {
                install(BaseMySqlModule())
                "migration"
            }
            MySqlBaseModuleMode.INFRA_ONLY -> {
                install(BaseMySqlInfraModule())
                BaseMySqlInfraModule.MYSQL_MIGRATION_DATA_SOURCE
            }
        }

        install(MySqlHostModule())
        install(MySqlSessionFactoryModule())

        install(MySqlQueryInterceptorsModule)

        install(ServiceQuerySniperModule())

        install(
            SessionFactoryLifecycleModule(
                nameForLogs = "MySQL",
                sessionFactoryProvider = getProvider(
                    Key.get(SessionFactory::class.java, MySqlReadWrite::class.java),
                ),
                readOnlySessionFactoryProvider = getProvider(
                    Key.get(SessionFactory::class.java, MySqlReadOnly::class.java),
                ),
                migrationConfiguration = migrationResourcePath?.let { resourcePath ->
                    SchemaMigrationConfiguration(
                        dataSourceProvider = getProvider(
                            Key.get(DataSource::class.java, Names.named(migrationDataSourceName)),
                        ),
                        resourcePath = resourcePath,
                    )
                },
            ),
        )
    }
}

enum class MySqlBaseModuleMode {
    /** [BaseMySqlModule] — includes MySQL migration [javax.sql.DataSource]. */
    FULL,

    /** [BaseMySqlInfraModule] — for dual-db; CRDB owns `@Named("migration")`. */
    INFRA_ONLY,
}
