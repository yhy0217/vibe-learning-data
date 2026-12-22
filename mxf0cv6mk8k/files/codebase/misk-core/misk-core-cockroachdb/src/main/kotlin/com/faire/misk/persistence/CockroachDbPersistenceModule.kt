package com.faire.misk.persistence

import com.faire.core.misk.inject.KAbstractModule
import com.faire.encryption.StringEncryptionKeyModule
import com.faire.persistence.BaseCockroachDbModule
import com.faire.persistence.CockroachDbConnectionConfigModule
import com.faire.persistence.CockroachDbMetricsModule
import com.faire.persistence.CockroachDbQueryInterceptorsModule
import com.faire.persistence.CrdbReadOnly
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.CrdbTransactorModule
import com.faire.persistence.SchemaMigrationConfiguration
import com.faire.persistence.ServiceQuerySniperModule
import com.faire.persistence.SessionFactoryLifecycleModule
import com.google.inject.Key
import com.google.inject.name.Names
import org.hibernate.SessionFactory
import javax.sql.DataSource

/**
 * Shared CockroachDB persistence wiring for [CockroachDbModule] and [FaireMiskDualDbModule].
 *
 * Does not install capabilities, health checks, or startup lifecycle.
 */
class CockroachDbPersistenceModule(
    /**
     * When true, installs [CrdbTransactorModule] and [ServiceQuerySniperModule]. Dual-db services
     * set this to false because [com.faire.persistence.TransactorRouterModule] owns the transactor
     * and sniper is installed by [FaireMiskMySqlPersistenceModule].
     */
    private val installTransactor: Boolean = true,
    private val migrationResourcePath: String?,
) : KAbstractModule() {
    override fun configure() {
        // Services with Hibernate persistence may read/write encrypted columns, so provide the
        // string-encryption-key here rather than unconditionally in FaireMiskServiceModule.
        install(StringEncryptionKeyModule)

        install(BaseCockroachDbModule())
        install(CockroachDbConnectionConfigModule())
        install(CockroachDbSessionFactoryModule())

        install(CockroachDbQueryInterceptorsModule)

        install(CockroachDbMetricsModule)

        install(
            SessionFactoryLifecycleModule(
                nameForLogs = "CockroachDB",
                sessionFactoryProvider = getProvider(
                    Key.get(SessionFactory::class.java, CrdbReadWrite::class.java),
                ),
                readOnlySessionFactoryProvider = getProvider(
                    Key.get(SessionFactory::class.java, CrdbReadOnly::class.java),
                ),
                migrationConfiguration = migrationResourcePath?.let {
                    SchemaMigrationConfiguration(
                        dataSourceProvider = getProvider(
                            Key.get(DataSource::class.java, Names.named("migration")),
                        ),
                        resourcePath = it,
                    )
                },
            ),
        )

        if (installTransactor) {
            install(CrdbTransactorModule)
            install(ServiceQuerySniperModule())
        }
    }
}
