package com.faire.misk.logging

import com.faire.core.logging.TestErrorAppender
import org.junit.jupiter.api.extension.AfterEachCallback
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext

internal object TestErrorAppenderWatcher : BeforeEachCallback, AfterEachCallback {
    override fun beforeEach(context: ExtensionContext) {
        TestErrorAppender.reset()
    }

    override fun afterEach(context: ExtensionContext) {
        val hasUnexpectedErrors = TestErrorAppender.takeEntries().toSet()
        val unexpectedThrowables = mutableListOf<Throwable>()
        // Don't throw an exception if the test wasn't successful so we don't hide the real exception
        if (hasUnexpectedErrors.isNotEmpty() && !context.executionException.isPresent) {
            val messagePrefix = "Unexpected ERROR messages were logged:"
            val joinedUnexpectedErrorMessages = hasUnexpectedErrors.joinToString("; ") { logData ->
                listOfNotNull(
                    logData.message,
                    logData.throwable?.let { throwable ->
                        unexpectedThrowables.add(throwable)
                        " with exception ${throwable.stackTraceToString()}"
                    },
                ).joinToString("")
            }
            throw AssertionError("$messagePrefix $joinedUnexpectedErrorMessages").apply {
                for (throwable in unexpectedThrowables) {
                    addSuppressed(throwable)
                }
            }
        }
    }
}
