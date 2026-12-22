package com.faire.misk.tracing

import com.faire.core.env.Env.Companion.PRODUCTION
import com.faire.core.env.FakeEnv
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.session.TestSessionDataProviderType
import com.faire.core.session.UserSessionLocation
import com.faire.core.session.UserSessionLocationProvider
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.proto.data.BasicUser
import com.faire.proto.data.UserRole
import com.faire.webserver.TracingHeaders
import com.google.inject.util.Modules
import datadog.trace.api.DDTags
import io.opentracing.mock.MockSpan
import io.opentracing.mock.MockTracer
import io.opentracing.tag.Tags
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.NetworkInterceptor
import misk.web.WebActionModule
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test
import java.time.Duration

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class TraceSamplingInterceptorTest {

    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var tracer: MockTracer

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    // TODO: Implement gRPC tests

    @Test
    fun `given sampled traceparent should set SAMPLING_PRIORITY span tag`() {
        val validTraceparent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
        val validTracestate = "congo=t61rcWkgMzE"

        val headers = httpHeadersOf(
            "traceparent" to validTraceparent,
            "tracestate" to validTracestate,
        )

        val response = endpointInvoker.invoke(path, headers = headers)
        assertThat(response.headers).doesNotContain(TracingHeaders.HEADER_B3_SAMPLED to "0")
        assertThat(response.headers).doesNotContain(TracingHeaders.HEADER_B3_SAMPLED to "1")

        val tags = tracer.getHttpActionSpan().tags()
        assertThat(tags).containsEntry(DDTags.MANUAL_KEEP, true)
        assertThat(tags).containsEntry(Tags.SAMPLING_PRIORITY.key, 2)
    }

    @Disabled("See FD-257787")
    @Test
    fun `given not-sampled traceparent should not set SAMPLING_PRIORITY span tag`() {
        val validTraceparent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-00"
        val validTracestate = "congo=t61rcWkgMzE"

        val headers = httpHeadersOf(
            "traceparent" to validTraceparent,
            "tracestate" to validTracestate,
        )

        val response = endpointInvoker.invoke(path, headers = headers)
        assertThat(response.headers).doesNotContain(TracingHeaders.HEADER_B3_SAMPLED to "0")
        assertThat(response.headers).doesNotContain(TracingHeaders.HEADER_B3_SAMPLED to "1")

        val tags = tracer.getHttpActionSpan().tags()
        assertThat(tags).doesNotContainKey(DDTags.MANUAL_KEEP)
        assertThat(tags).doesNotContainKey(Tags.SAMPLING_PRIORITY.key)
    }

    @Test
    fun `given sampled traceparent without tracestate, should set SAMPLING_PRIORITY span tag`() {
        val validTraceparent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"

        val headers = httpHeadersOf("traceparent" to validTraceparent)

        val response = endpointInvoker.invoke(path, headers = headers)
        assertThat(response.headers).doesNotContain(TracingHeaders.HEADER_B3_SAMPLED to "0")
        assertThat(response.headers).doesNotContain(TracingHeaders.HEADER_B3_SAMPLED to "1")

        val tags = tracer.getHttpActionSpan().tags()
        assertThat(tags).containsEntry(DDTags.MANUAL_KEEP, true)
        assertThat(tags).containsEntry(Tags.SAMPLING_PRIORITY.key, 2)
    }

    @Disabled("See FD-257787")
    @Test
    fun `given valid Faire tracestate with span relation link, should set span link tag`() {
        val validTraceparent = "00-4bf92f3577b34da6a3ce929d0e0e4736-10f067aa0ba902b7-01"
        val validFaireTracestate = "fa=sr:link"

        val headers = httpHeadersOf(
            "traceparent" to validTraceparent,
            "tracestate" to validFaireTracestate,
        )

        val response = endpointInvoker.invoke(path, headers = headers)
        assertThat(response.headers).doesNotContain(TracingHeaders.HEADER_B3_SAMPLED to "0")
        assertThat(response.headers).doesNotContain(TracingHeaders.HEADER_B3_SAMPLED to "1")

        val tags = tracer.getHttpActionSpan().tags()
        assertThat(tags).containsEntry("_dd.span_links", """[{"flags":1,"span_id":"10f067aa0ba902b7","trace_id":"4bf92f3577b34da6a3ce929d0e0e4736","tracestate":"fa=sr:link"}]""")
        assertThat(tags).containsEntry(DDTags.MANUAL_KEEP, true)
        assertThat(tags).containsEntry(Tags.SAMPLING_PRIORITY.key, 2)
    }

    @Test
    fun `given HEADER_B3_SAMPLED == 1 and env == PRODUCTION and user is admin, should return HEADER_B3_SAMPLED response header = 1 and set MANUAL_KEEP span tag`() {
        env.of(PRODUCTION) {
            sessionDataProvider.set(adminUser)

            val headers = httpHeadersOf(TracingHeaders.HEADER_B3_SAMPLED to "1")
            val response = endpointInvoker.invoke(path, headers = headers)
            assertThat(response.headers).contains(TracingHeaders.HEADER_B3_SAMPLED to "1")

            val tags = tracer.getHttpActionSpan().tags()
            assertThat(tags).containsEntry(DDTags.MANUAL_KEEP, true)
            assertThat(tags).containsEntry(Tags.SAMPLING_PRIORITY.key, 2)
        }
    }

    @Disabled("See FD-257787")
    @Test
    fun `given HEADER_B3_SAMPLED == 1 and env == PRODUCTION and user is not admin, should return HEADER_B3_SAMPLED response header = 0 and not set MANUAL_KEEP span tag`() {
        env.of(PRODUCTION) {
            sessionDataProvider.set(brandUser)

            val headers = httpHeadersOf(TracingHeaders.HEADER_B3_SAMPLED to "1")
            val response = endpointInvoker.invoke(path, headers = headers)
            assertThat(response.headers).contains(TracingHeaders.HEADER_B3_SAMPLED to "0")

            val tags = tracer.getHttpActionSpan().tags()
            assertThat(tags).doesNotContainKey(DDTags.MANUAL_KEEP)
            assertThat(tags).doesNotContainKey(Tags.SAMPLING_PRIORITY.key)
        }
    }

    @Test
    fun `given HEADER_B3_SAMPLED == 1 and env == PRODUCTION and user is impersonating, should return HEADER_B3_SAMPLED response header = 0 and not set MANUAL_KEEP span tag`() {
        env.of(PRODUCTION) {
            sessionDataProvider.set(brandUser, isEmployeeImpersonating = true)

            val headers = httpHeadersOf(TracingHeaders.HEADER_B3_SAMPLED to "1")
            val response = endpointInvoker.invoke(path, headers = headers)
            assertThat(response.headers).contains(TracingHeaders.HEADER_B3_SAMPLED to "1")

            val tags = tracer.getHttpActionSpan().tags()
            assertThat(tags).containsEntry(DDTags.MANUAL_KEEP, true)
            assertThat(tags).containsEntry(Tags.SAMPLING_PRIORITY.key, 2)
        }
    }

    @Test
    fun `given HEADER_B3_SAMPLED == 1 but env != PRODUCTION, should return HEADER_B3_SAMPLED response header = 1 and set MANUAL_KEEP span tag`() {
        val headers = httpHeadersOf(TracingHeaders.HEADER_B3_SAMPLED to "1")

        val response = endpointInvoker.invoke(path, headers = headers)
        assertThat(response.headers).contains(TracingHeaders.HEADER_B3_SAMPLED to "1")

        val tags = tracer.getHttpActionSpan().tags()
        assertThat(tags).containsEntry(DDTags.MANUAL_KEEP, true)
        assertThat(tags).containsEntry(Tags.SAMPLING_PRIORITY.key, 2)
    }

    @Test
    fun `given HEADER_B3_FLAGS == 1 and env == PRODUCTION, should return HEADER_B3_SAMPLED response header = 1 and set MANUAL_KEEP span tag`() {
        env.of(PRODUCTION) {
            sessionDataProvider.set(adminUser)

            val headers = httpHeadersOf(TracingHeaders.HEADER_B3_FLAGS to "1")

            val response = endpointInvoker.invoke(path, headers = headers)
            assertThat(response.headers).contains(TracingHeaders.HEADER_B3_SAMPLED to "1")

            val tags = tracer.getHttpActionSpan().tags()
            assertThat(tags).containsEntry(DDTags.MANUAL_KEEP, true)
            assertThat(tags).containsEntry(Tags.SAMPLING_PRIORITY.key, 2)
        }
    }

    @Test
    fun `given HEADER_B3_FLAGS == 1 but env != PRODUCTION, should return HEADER_B3_SAMPLED response header = 1 and set MANUAL_KEEP span tag`() {
        val headers = httpHeadersOf(TracingHeaders.HEADER_B3_FLAGS to "1")

        val response = endpointInvoker.invoke(path, headers = headers)
        assertThat(response.headers).contains(TracingHeaders.HEADER_B3_SAMPLED to "1")

        val tags = tracer.getHttpActionSpan().tags()
        assertThat(tags).containsEntry(DDTags.MANUAL_KEEP, true)
        assertThat(tags).containsEntry(Tags.SAMPLING_PRIORITY.key, 2)
    }

    @Disabled("See FD-257787")
    @Test
    fun `given HEADER_B3_FLAGS == 0 and HEADER_B3_SAMPLED == 0, shouldn't return HEADER_B3_SAMPLED response header and does not set MANUAL_KEEP span tag`() {
        sessionDataProvider.set(adminUser)

        val response = endpointInvoker.invoke(path)
        assertThat(response.headers).doesNotContain(
            TracingHeaders.HEADER_B3_SAMPLED to "0",
            TracingHeaders.HEADER_B3_SAMPLED to "1",
        )

        val tags = tracer.getHttpActionSpan().tags()
        assertThat(tags).doesNotContainKey(DDTags.MANUAL_KEEP)
        assertThat(tags).doesNotContainKey(Tags.SAMPLING_PRIORITY.key)
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(
                Modules.override(TestMiskCoreModule()).with(
                    TestSessionDataProviderModule(type = TestSessionDataProviderType.GLOBAL),
                    object : KAbstractModule() {
                        override fun configure() {
                            // Using CoreUserSessionLocationProvider would implicitly cause RealAudienceProfileLookupCache
                            // to try to create Direct executor which throws in some of the mocked env.production tests
                            bind<UserSessionLocationProvider>().to<NoopUserSessionLocationProvider>()
                        }
                    },
                ),
            )
            install(WebActionModule.create<TestRestAction>())

            multibind<NetworkInterceptor.Factory>().to<TraceSamplingInterceptor.Factory>()
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestRestAction @Inject constructor() : WebAction {
            @Get(path)
            @Unauthenticated
            fun call(): String = "Hello, world"
        }
    }

    @Singleton
    private class NoopUserSessionLocationProvider @Inject constructor() : UserSessionLocationProvider() {
        override fun getSessionInfo(): SessionInfo = LoggedOutSessionInfo

        override fun getBrandGeoConstraintForSession(): UserSessionLocation? = null

        override fun augmentSessionLocation(initialSessionLocation: UserSessionLocation): UserSessionLocation {
            return UserSessionLocation()
        }
    }
}

private val adminUser: BasicUser = BasicUser(roles = listOf(UserRole.ADMIN))
private val brandUser: BasicUser = BasicUser(roles = listOf(UserRole.MAKER))

private const val path = "/call/trace"

private const val HTTP_ACTION_OPERATION = "http.action"
private val SPAN_FINISH_TIMEOUT: Duration = Duration.ofSeconds(5)

private fun MockTracer.getHttpActionSpan(): MockSpan {
    Awaitility.await()
        .atMost(SPAN_FINISH_TIMEOUT)
        .until { finishedSpans().any { it.operationName() == HTTP_ACTION_OPERATION } }
    return finishedSpans().single { it.operationName() == HTTP_ACTION_OPERATION }
}
