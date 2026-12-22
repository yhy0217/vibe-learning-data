package com.faire.misk.logging

import com.faire.core.env.FakeEnvModule
import com.faire.core.misk.inject.KAbstractModule

/**
 * A minimal module that installs the necessary modules for logging in tests. This module is useful for test suites
 * that want to assert on logs, but do not want to incur a larger DI cost.
 */
object MinimalTestLoggingModule : KAbstractModule() {
    override fun configure() {
        install(FakeEnvModule)
        install(TestLoggingMonitorModule(FaireMiskLogMetadataEnhancer()))
    }
}
