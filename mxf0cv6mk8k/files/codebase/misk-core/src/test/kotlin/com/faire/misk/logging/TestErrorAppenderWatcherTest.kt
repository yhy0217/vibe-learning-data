package com.faire.misk.logging

import com.faire.core.logging.LogLevel
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtensionContext

@TagProductArea(ProductArea.BACKEND_TEST_INFRA)
internal class TestErrorAppenderWatcherTest {

    @Test
    fun `beforeEach clears entries logged before the previous test's cleanup ran`() {
        TestErrorAppender.log(LogLevel.ERROR, null, mapOf(), "stale error from a prior test", null)

        TestErrorAppenderWatcher.beforeEach(mockk<ExtensionContext>())

        assertThat(TestErrorAppender.messages).isEmpty()
    }
}
