package com.faire.misk.logging

import com.faire.core.logging.LogLevel
import com.faire.core.logging.Logger
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.junit.jupiter.api.extension.AfterEachCallback
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext

@Singleton
internal class LogLevelSetter @Inject constructor() : BeforeEachCallback, AfterEachCallback {
    private var previousLogLevel: LogLevel? = null

    override fun beforeEach(context: ExtensionContext) {
        val logLevelAnnotation = context.testMethod.get().getAnnotation(WithLogLevel::class.java)
        if (logLevelAnnotation != null) {
            previousLogLevel = Logger.filterLogLevel
            Logger.filterLogLevel = logLevelAnnotation.logLevel
        }
    }

    override fun afterEach(context: ExtensionContext) {
        val saved = previousLogLevel
        if (saved != null) {
            Logger.filterLogLevel = saved
        }
        previousLogLevel = null
    }
}
