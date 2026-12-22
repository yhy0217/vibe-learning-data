package com.faire.shipping

import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.DatabaseSelector
import com.faire.persistence.DatabaseType
import com.faire.persistence.MySqlReadWrite
import com.faire.persistence.RoutingTransactor
import com.faire.persistence.TransactionManager
import com.faire.persistence.Transactor
import com.faire.persistence.TransactorRouter
import com.google.inject.Provides
import io.opentracing.util.GlobalTracer
import jakarta.inject.Singleton
import misk.scope.ActionScoped

/**
 * Interim alias of `@CrdbReadWrite` and [RoutingTransactor] to the service's `@MySqlReadWrite`
 * [Transactor] for MySQL-only test graphs (e.g. [TestShippingAppModule]) so dual-DB-aware code is
 * constructible without a real CRDB binding.
 *
 * Production shipping gets CRDB from [com.faire.misk.persistence.FaireMiskDualDbModule].
 */
object InterimCrdbTransactorModule : KAbstractModule() {
    override fun configure() = Unit

    @Provides
    @Singleton
    @CrdbReadWrite
    internal fun provideInterimCrdbReadWriteTransactor(@MySqlReadWrite transactor: Transactor): Transactor =
        transactor

    @Provides
    @Singleton
    internal fun provideInterimRoutingTransactor(
        @MySqlReadWrite transactor: Transactor,
        transactionManager: TransactionManager,
        databaseSelector: ActionScoped<DatabaseSelector>,
        databaseSelectorActionScopeManager: DatabaseSelector.Companion.ActionScopeManager,
    ): RoutingTransactor = TransactorRouter(
        mySqlTransactor = transactor,
        crdbTransactor = transactor,
        transactionManager = transactionManager,
        databaseSelector = databaseSelector,
        databaseSelectorActionScopeManager = databaseSelectorActionScopeManager,
        defaultDatabaseType = DatabaseType.MYSQL,
        tracer = GlobalTracer.get(),
    )
}
