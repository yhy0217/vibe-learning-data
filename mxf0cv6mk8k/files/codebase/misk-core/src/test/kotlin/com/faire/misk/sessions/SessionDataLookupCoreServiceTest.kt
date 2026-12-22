package com.faire.misk.sessions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDurationConstants
import com.faire.core.session.SessionDurationConstants.LOGGED_OUT_SESSION_SECONDS
import com.faire.core.session.SessionSettings.USER_SESSION_DURATIONS
import com.faire.core.time.TestClock
import com.faire.metrics.FakeMetricsClient
import com.faire.misk.sessions.SessionDataLookupService.Companion.SESSION_LOOKUP_STATUS
import com.faire.misk.sessions.SessionDataLookupService.Companion.SESSION_LOOKUP_TYPES
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SESSIONS)
internal class SessionDataLookupCoreServiceTest {

    private val metricsClient = FakeMetricsClient()
    private val settings = mockk<Settings>(relaxed = true)
    private val clock = TestClock()

    private val service = object : SessionDataLookupCoreService(metricsClient, settings, clock) {
        fun extractLastTokenForTest(input: String?) = extractLastToken(input)
        fun loggedOutExpiresAtForTest() = loggedOutExpiresAt()
        fun logMetricForTest(type: SESSION_LOOKUP_TYPES, status: SESSION_LOOKUP_STATUS) = logMetric(type, status)
    }

    @BeforeEach
    fun setUp() {
        metricsClient.resetMetrics()
    }

    @Test
    fun `extractLastToken returns last non-blank trimmed token from a comma-separated list`() {
        assertThat(service.extractLastTokenForTest("a, b , c")).isEqualTo("c")
    }

    @Test
    fun `extractLastToken returns single value unchanged`() {
        assertThat(service.extractLastTokenForTest("token")).isEqualTo("token")
    }

    @Test
    fun `extractLastToken returns null for a blank-only comma list`() {
        assertThat(service.extractLastTokenForTest(" , ,   ")).isNull()
    }

    @Test
    fun `extractLastToken returns null for a null input`() {
        assertThat(service.extractLastTokenForTest(null)).isNull()
    }

    @Test
    fun `loggedOutExpiresAt returns millis derived from configured duration plus expiry buffer`() {
        every { settings.get(USER_SESSION_DURATIONS) } returns mapOf(
            SessionDurationConstants.SessionDurationConfigKey.DEFAULT to LOGGED_OUT_SESSION_SECONDS,
        )

        assertThat(service.loggedOutExpiresAtForTest()).isEqualTo(expectedLoggedOutExpiresAt(clock))
    }

    @Test
    fun `loggedOutExpiresAt returns null when configured duration is absent`() {
        every { settings.get(USER_SESSION_DURATIONS) } returns mapOf()

        assertThat(service.loggedOutExpiresAtForTest()).isNull()
    }

    @Test
    fun `logMetric increments lookup counter with the expected type and status labels`() {
        service.logMetricForTest(SESSION_LOOKUP_TYPES.JWT, SESSION_LOOKUP_STATUS.SUCCESS)

        assertSessionLookupMetricLogged(metricsClient, SESSION_LOOKUP_TYPES.JWT, SESSION_LOOKUP_STATUS.SUCCESS)
    }
}
