package com.faire.misk.logging

import com.faire.api_impressions.ApiEventsWebserverKinesisRecorder
import com.faire.api_impressions.ApiEventsWebserverKinesisRecorder.EndpointImpression
import com.faire.api_impressions.DoNotRecordEndpointImpression
import com.faire.api_impressions.DoNotRecordEndpointImpression.Reason.STAGING_ONLY
import com.faire.api_impressions.EndpointImpressionsModule
import com.faire.core.env.ServiceName
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.API_EVENTS_WEBSERVER_STREAM
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Delete
import misk.web.Get
import misk.web.NetworkInterceptor
import misk.web.Patch
import misk.web.PathParam
import misk.web.Put
import misk.web.RequestBody
import misk.web.WebActionModule
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import com.faire.events.proto.EndpointImpression as EndpointImpressionProto

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class EndpointImpressionRecordingInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var apiEventsWebserverKinesisRecorder: ApiEventsWebserverKinesisRecorder

    @Inject
    private lateinit var clock: TestClock

    private val headers = httpHeadersOf("User-Agent" to "test_agent", "X-Request-ID" to "test_request")

    @Test
    fun `startup and request records are made correctly`() {
        apiEventsWebserverKinesisRecorder.flush()
        val expectedPodStartInstant = clock.currentInstant()
        assertThat(kinesisFirehoseClient.popRecords(API_EVENTS_WEBSERVER_STREAM)).containsExactlyInAnyOrder(
            EndpointImpression(
                path = "/api/get",
                method = "GET",
                eventType = EndpointImpressionProto.ImpressionType.STARTUP,
                podStartedAt = expectedPodStartInstant,
                createdAt = expectedPodStartInstant,
            ),
            EndpointImpression(
                path = "/api/put/{token}",
                method = "PUT",
                eventType = EndpointImpressionProto.ImpressionType.STARTUP,
                podStartedAt = expectedPodStartInstant,
                createdAt = expectedPodStartInstant,
            ),
            EndpointImpression(
                path = "/api/patch/{token}",
                method = "PATCH",
                eventType = EndpointImpressionProto.ImpressionType.STARTUP,
                podStartedAt = expectedPodStartInstant,
                createdAt = expectedPodStartInstant,
            ),
            EndpointImpression(
                path = "/api/delete/{token}",
                method = "DELETE",
                eventType = EndpointImpressionProto.ImpressionType.STARTUP,
                podStartedAt = expectedPodStartInstant,
                createdAt = expectedPodStartInstant,
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        endpointInvoker.put(
            path = "/api/put/t_token",
            headers = headers,
            request = "",
        )
        val expectedCreatedAtInstant = clock.currentInstant()

        clock.advance(2, TimeUnit.HOURS)
        // Should drop this one
        endpointInvoker.put(
            path = "/api/put/t_token",
            headers = headers,
            request = "",
        )
        // Should not be recorded
        endpointInvoker.get(path = "/staging-only", headers = headers)

        apiEventsWebserverKinesisRecorder.flush()

        assertThat(kinesisFirehoseClient.popRecords(API_EVENTS_WEBSERVER_STREAM)).containsExactly(
            EndpointImpression(
                path = "/api/put/{token}",
                method = "PUT",
                eventType = EndpointImpressionProto.ImpressionType.REQUEST,
                podStartedAt = expectedPodStartInstant,
                createdAt = expectedCreatedAtInstant,
            ),
        )
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())
            install(WebActionModule.create<TestAction>())
            bind<ServiceName>().toInstance(ServiceName("misk-service"))
            install(EndpointImpressionsModule)
            multibind<NetworkInterceptor.Factory>().to<EndpointImpressionRecordingInterceptor.Factory>()
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            @Get("/api/get")
            @Unauthenticated
            fun get(): String {
                return ""
            }

            @Patch("/api/patch/{token}")
            @Unauthenticated
            fun patch(
                @Suppress("UnusedParameter") @PathParam("token") token: String,
                @Suppress("UnusedParameter") @RequestBody request: String,
            ): String {
                return ""
            }

            @Put("/api/put/{token}")
            @Unauthenticated
            fun put(
                @Suppress("UnusedParameter") @PathParam("token") token: String,
                @Suppress("UnusedParameter") @RequestBody request: String,
            ): String {
                return ""
            }

            @Delete("/api/delete/{token}")
            @Unauthenticated
            fun delete(@Suppress("UnusedParameter") @PathParam("token") token: String): String {
                return ""
            }

            @Get("/staging-only")
            @Unauthenticated
            @DoNotRecordEndpointImpression(reason = STAGING_ONLY)
            fun stagingOnly(): String {
                return ""
            }
        }
    }
}
