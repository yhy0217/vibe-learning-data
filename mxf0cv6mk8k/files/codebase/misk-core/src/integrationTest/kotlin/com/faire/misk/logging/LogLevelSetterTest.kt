package com.faire.misk.logging

import com.faire.core.logging.LogLevel
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.test.WithLogLevel
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.OBSERVABILITY)
internal class LogLevelSetterTest {
    @MiskTestModule
    private val module = TestModule()

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `info is logged when annotation is set to info`() {
        val logger = Logger.getLogger(ProductArea.TEST)

        logger.info("Test info log")
        assertThat(TestInfoAppender.removeLastMessageContaining("Test info log")).isNotEmpty()

        logger.warn("Test warn log")
        assertThat(TestWarningAppender.removeLastMessageContaining("Test warn log")).isNotEmpty()

        logger.error("Test error log")
        assertThat(TestErrorAppender.removeLastMessageContaining("Test error log")).isNotEmpty()
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `annotation with warn filters out info`() {
        val logger = Logger.getLogger(ProductArea.TEST)

        // Info is logged to test appender
        logger.info("Test info log")
        assertThat(TestInfoAppender.removeLastMessageContaining("Test info log")).isNull()

        logger.warn("Test warn log")
        assertThat(TestWarningAppender.removeLastMessageContaining("Test warn log")).isNotNull()

        logger.error("Test error log")
        assertThat(TestErrorAppender.removeLastMessageContaining("Test error log")).isNotNull()
    }

    @Test
    @WithLogLevel(LogLevel.ERROR)
    fun `annotation with error filters out info and warn`() {
        val logger = Logger.getLogger(ProductArea.TEST)
        logger.info("Test info log")
        assertThat(TestInfoAppender.removeLastMessageContaining("Test info log")).isNull()

        logger.warn("Test warn log")
        assertThat(TestWarningAppender.removeLastMessageContaining("Test warn log")).isNull()

        logger.error("Test error log")
        assertThat(TestErrorAppender.removeLastMessageContaining("Test error log")).isNotNull()
    }

    @Test
    @WithLogLevel(LogLevel.OFF)
    fun `annotation with logs off filters out all logs`() {
        val logger = Logger.getLogger(ProductArea.TEST)
        logger.info("Test info log")
        assertThat(TestInfoAppender.removeLastMessageContaining("Test info log")).isNull()

        logger.warn("Test warn log")
        assertThat(TestWarningAppender.removeLastMessageContaining("Test warn log")).isNull()

        logger.error("Test error log")
        assertThat(TestErrorAppender.removeLastMessageContaining("Test error log")).isNull()
    }

    private class TestModule : RequestLoggingTestModuleBase() {
        override fun configureOther() {
            Logger.filterLogLevel = LogLevel.ALL
        }
    }
}
