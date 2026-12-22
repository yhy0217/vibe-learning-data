package com.faire.misk.logging

import com.faire.core.env.Env
import com.faire.core.inject.getInstance
import com.faire.core.logging.LogLevel
import com.faire.core.logging.LogMetadataEnhancer
import com.faire.core.logging.Logger
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.time.Clock
import com.google.inject.Injector
import misk.testing.retrieve
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext

internal class TestLogAppenderConfigurer(
    private val logMetadataEnhancer: LogMetadataEnhancer?,
) : BeforeEachCallback {
    override fun beforeEach(context: ExtensionContext) {
        // Default log level to error only. Use @WithLogLevel to adjust as needed per test
        Logger.filterLogLevel = LogLevel.ERROR
        TestInfoAppender.reset()
        TestWarningAppender.reset()
        TestErrorAppender.reset()

        val logWatchers = setOf(
            TestErrorAppender.getFactory(),
            TestWarningAppender.getFactory(),
            TestInfoAppender.getFactory(),
        )

        // Use a real clock so the time values are correct in the test console.
        val realLoggerClock = Clock()

        val injector = context.retrieve<Injector>("injector")
        val env = injector.getInstance<Env>()
        Logger.setInstances(env, realLoggerClock, null, logWatchers, logMetadataEnhancer)
    }
}
