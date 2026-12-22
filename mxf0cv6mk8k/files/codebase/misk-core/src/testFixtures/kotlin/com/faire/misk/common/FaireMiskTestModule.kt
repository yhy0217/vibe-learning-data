package com.faire.misk.common

import com.faire.common.test.TestSetupTeardownHook
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.logging.TestLoggingMonitorModule
import com.faire.test.DefaultFaireTestModule
import com.faire.test.ResettableFakeModule
import com.faire.test.ResettableFakeResetHook
import org.junit.jupiter.api.extension.AfterEachCallback
import org.junit.jupiter.api.extension.BeforeEachCallback

/**
 * The misk-test (`@MiskTest`) replacement for the `FaireTestRule` defaults: core test modules and the per-test resets
 * the JUnit 4 rule ran (clock, log appenders, `@ForTests` closeables, resettable fakes). It installs no database; tests
 * that used `FairePersistenceTestRule` install `PersistenceMiskTestModule` instead. [installGsonTypeAdaptersModule]
 * defaults to `true`, like `FaireTestRule.Builder`.
 */
class FaireMiskTestModule(
    private val installGsonTypeAdaptersModule: Boolean = true,
) : KAbstractModule() {
    override fun configure() {
        install(DefaultFaireTestModule(installGsonTypeAdaptersModule = installGsonTypeAdaptersModule))
        install(ResettableFakeModule)
        bindSet<TestSetupTeardownHook> {
            to<ResettableFakeResetHook>()
        }
        multibind<BeforeEachCallback>().to<ResetTestClock>()
        multibind<AfterEachCallback>().to<ForTestsAutoCloser>()
        install(TestLoggingMonitorModule())
    }
}
