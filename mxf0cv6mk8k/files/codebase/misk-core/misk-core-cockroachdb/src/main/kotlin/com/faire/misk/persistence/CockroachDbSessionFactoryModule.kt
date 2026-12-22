package com.faire.misk.persistence

import com.faire.core.env.ConfigVars
import com.faire.core.env.Env
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.CockroachConfigKey.COCKROACHDB_ONLY_FOLLOWER_READS
import com.faire.persistence.CockroachDbConnectionConfigModule
import com.faire.persistence.CockroachDbSessionFactory
import com.faire.persistence.CockroachDbSnoopingConnectionProvider
import com.faire.persistence.CrdbReadOnly
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.migrations.CockroachDatabaseCreator
import com.faire.persistence.replicaFollowerReadsEnabled
import com.google.inject.Provides
import jakarta.inject.Singleton
import org.hibernate.SessionFactory

/**
 * Provides [CrdbReadWrite] and [CrdbReadOnly] [SessionFactory] bindings for CockroachDB. Requires the
 * connection-config bindings from [CockroachDbConnectionConfigModule].
 *
 * Install this module when you need CockroachDB session factories but want to control the
 * transactor binding separately (e.g. in a dual-database module that uses
 * [com.faire.persistence.TransactorRouter]).
 *
 * [CockroachDbModule] already installs this module, so it should not be installed again
 * alongside [CockroachDbModule].
 */
class CockroachDbSessionFactoryModule : KAbstractModule() {
    override fun configure() {}

    @Provides
    @Singleton
    @CrdbReadWrite
    internal fun providesSessionFactory(
        env: Env,
        configVars: ConfigVars,
        cockroachDbSessionFactory: CockroachDbSessionFactory,
        snoopingConnectionProvider: CockroachDbSnoopingConnectionProvider,
        cockroachDatabaseCreator: CockroachDatabaseCreator,
    ): SessionFactory {
        if (env.isLocal) {
            cockroachDatabaseCreator.createIfMissing()
        }
        return cockroachDbSessionFactory.create(
            connectionProvider = snoopingConnectionProvider,
            replica = false,
            onlyFollowerReads = configVars.getBoolean(COCKROACHDB_ONLY_FOLLOWER_READS),
        )
    }

    @Provides
    @Singleton
    @CrdbReadOnly
    internal fun providesReadOnlySessionFactory(
        cockroachDbSessionFactory: CockroachDbSessionFactory,
        snoopingConnectionProvider: CockroachDbSnoopingConnectionProvider,
        configVars: ConfigVars,
    ): SessionFactory {
        return cockroachDbSessionFactory.create(
            connectionProvider = snoopingConnectionProvider,
            replica = true,
            onlyFollowerReads = configVars.replicaFollowerReadsEnabled(),
        )
    }
}
