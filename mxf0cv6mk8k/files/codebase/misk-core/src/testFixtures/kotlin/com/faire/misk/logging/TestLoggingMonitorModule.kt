package com.faire.misk.logging

import com.faire.core.logging.LogMetadataEnhancer
import com.faire.core.misk.inject.InstallOnceModule
import org.junit.jupiter.api.extension.AfterEachCallback
import org.junit.jupiter.api.extension.BeforeEachCallback

/**
 * Sets up logging monitors for tests.  Use [TestErrorAppender], [TestWarningAppender], or [TestInfoAppender] to assert
 * specific things were logged in your tests.
 *
 * Note that if there are errors logged, your test has to acknowledge or assert them with [TestErrorAppender], or else
 * your test will fail.
 */
class TestLoggingMonitorModule(
    private val logMetadataEnhancer: LogMetadataEnhancer? = null,
) : InstallOnceModule() {
    override fun configure() {
        multibind<BeforeEachCallback>().toInstance(TestLogAppenderConfigurer(logMetadataEnhancer))
        multibind<BeforeEachCallback>().toInstance(TestErrorAppenderWatcher)
        multibind<AfterEachCallback>().toInstance(TestErrorAppenderWatcher)
        multibind<BeforeEachCallback>().to<LogLevelSetter>()
        multibind<AfterEachCallback>().to<LogLevelSetter>()
    }
}
