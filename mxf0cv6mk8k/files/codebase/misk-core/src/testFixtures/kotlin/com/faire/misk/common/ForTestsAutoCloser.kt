package com.faire.misk.common

import com.faire.common.test.ForTests
import com.faire.common.test.ResettableFake
import com.faire.core.executors.FaireExecutors
import com.faire.core.executors.TestFaireExecutors
import com.faire.persistence.TestQueryChecker
import jakarta.inject.Inject
import org.junit.jupiter.api.extension.AfterEachCallback
import org.junit.jupiter.api.extension.ExtensionContext

private const val MISK_REUSE_INJECTOR_STORE_KEY = "reuseInjector"

/**
 * Executor holders close last: other closeables (query checkers) drain work on those pools during
 * their own `close()`. Every `close()` is attempted so one failure cannot skip the rest of teardown,
 * except a fatal [Error], which propagates immediately rather than being masked as a suppressed
 * exception behind an earlier ordinary failure.
 */
class ForTestsAutoCloser @Inject internal constructor(
    @ForTests private val autoCloseablesForTest: List<AutoCloseable>,
) : AfterEachCallback {
    override fun afterEach(context: ExtensionContext) {
        if (context.isReusingMiskInjector()) {
            finishMethodOnReusedInjector()
        } else {
            closeAll()
        }
    }

    private fun closeAll() {
        val (executorHolders, others) = autoCloseablesForTest.partition {
            it is FaireExecutors || it is TestFaireExecutors
        }
        runAll(others + executorHolders) { it.close() }
    }

    private fun finishMethodOnReusedInjector() {
        val quiesceExecutors = autoCloseablesForTest.mapNotNull { closeable ->
            when (closeable) {
                is FaireExecutors -> { -> closeable.quiesce() }
                is TestFaireExecutors -> { -> closeable.quiesce() }
                else -> null
            }
        }
        val queryCheckers = autoCloseablesForTest.filterIsInstance<TestQueryChecker>()
        val resettableFakes = autoCloseablesForTest.filterIsInstance<ResettableFake>().filterNot { it is TestQueryChecker }
        val runQueryCheckers = queryCheckers.map { checker ->
            {
                checker.run()
                checker.clearQueries()
            }
        }
        runAll(quiesceExecutors + runQueryCheckers + resettableFakes.map { fake -> { fake.reset() } }) { it() }
    }

    private fun <T> runAll(items: List<T>, action: (T) -> Unit) {
        val failures = items.mapNotNull { item ->
            val failure = runCatching { action(item) }.exceptionOrNull()
            if (failure is Error) throw failure
            failure
        }

        val primaryFailure = failures.firstOrNull() ?: return
        failures.drop(1).forEach(primaryFailure::addSuppressed)
        throw primaryFailure
    }

    private fun ExtensionContext.isReusingMiskInjector(): Boolean {
        val rootTestClass = requiredTestInstances.allInstances.first().javaClass
        return getStore(ExtensionContext.Namespace.create(rootTestClass)).get(MISK_REUSE_INJECTOR_STORE_KEY) == true
    }
}
