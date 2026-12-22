package com.faire.misk.persistence

import com.faire.core.env.Env
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.MySqlReadOnly
import com.faire.persistence.MySqlReadWrite
import com.faire.persistence.MySqlSessionFactory
import com.faire.persistence.MySqlSnoopingConnectionProvider
import com.google.inject.Provides
import jakarta.inject.Singleton
import org.hibernate.SessionFactory

/**
 * Provides the [MySqlReadWrite] and [MySqlReadOnly] [SessionFactory] bindings for MySQL.
 *
 * Install this module when you need MySQL session factories but want to control the transactor
 * binding separately (e.g. in a dual-database module that uses [com.faire.persistence.TransactorRouter]).
 *
 * [FaireMiskMySqlPersistenceModule] already installs this module, so it should not be installed again
 * alongside [FaireMiskMysqlModule] or [FaireMiskDualDbModule].
 */
class MySqlSessionFactoryModule : KAbstractModule() {
    override fun configure() {}

    @Provides
    @Singleton
    @MySqlReadWrite
    internal fun providesSessionFactory(
        mySqlSessionFactory: MySqlSessionFactory,
        snoopingConnectionProvider: MySqlSnoopingConnectionProvider,
        env: Env,
    ): SessionFactory {
        return mySqlSessionFactory.create(
            connectionProvider = snoopingConnectionProvider,
            replica = false,
            isTest = env.isTest,
        )
    }

    @Provides
    @Singleton
    @MySqlReadOnly
    internal fun providesReadOnlySessionFactory(
        mySqlSessionFactory: MySqlSessionFactory,
        snoopingConnectionProvider: MySqlSnoopingConnectionProvider,
        env: Env,
    ): SessionFactory {
        return mySqlSessionFactory.create(
            connectionProvider = snoopingConnectionProvider,
            replica = true,
            isTest = env.isTest,
        )
    }
}
