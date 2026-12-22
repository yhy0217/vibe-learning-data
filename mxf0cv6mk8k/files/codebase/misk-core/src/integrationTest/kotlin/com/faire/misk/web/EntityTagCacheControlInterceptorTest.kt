package com.faire.misk.web

import com.faire.api.NotModifiedException
import com.faire.app.AppHeaders
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.GlobalTestSessionDataProvider
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.web.EntityTagCacheControlSettings.DISABLE_ETAG_CACHE_CONTROL_INTERCEPTOR
import com.faire.misk.web.exception.NotModifiedExceptionMapper
import com.faire.proto.data.BasicUser
import com.faire.proto.data.UserRole
import com.faire.settings.SettingsMutator
import com.faire.webserver.EntityTagCacheControlHeader
import com.google.common.net.HttpHeaders
import com.google.inject.Module
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.ApplicationInterceptor
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.Response
import misk.web.ResponseContentType
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.exceptions.ExceptionMapperModule
import misk.web.mediatype.MediaTypes
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class EntityTagCacheControlInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @BeforeEach
    fun setup() {
        sessionDataProvider.set(retailerUser)
    }

    @Test
    fun `sets etag, cache-control and age headers on annotated endpoint`() {
        val response = endpointInvoker.invoke(path = "/api/etag/home")
        assertThat(response.code).isEqualTo(200)
        assertThat(response.headers[HttpHeaders.ETAG]).isNotBlank()
        assertThat(response.headers[HttpHeaders.CACHE_CONTROL]).isEqualTo("max-age=300")
        assertThat(response.headers[HttpHeaders.AGE]).isEqualTo("0")
    }

    @Test
    fun `returns 304 when if-none-match matches the current etag`() {
        val etag = endpointInvoker.invoke(path = "/api/etag/home").headers[HttpHeaders.ETAG]!!

        val response = endpointInvoker.invoke(
            path = "/api/etag/home",
            headers = httpHeadersOf(HttpHeaders.IF_NONE_MATCH to etag),
        )

        assertThat(response.code).isEqualTo(304)
    }

    @Test
    fun `returns 200 with a fresh etag when if-none-match does not match`() {
        val response = endpointInvoker.invoke(
            path = "/api/etag/home",
            headers = httpHeadersOf(HttpHeaders.IF_NONE_MATCH to "\"stale-etag\""),
        )

        assertThat(response.code).isEqualTo(200)
        assertThat(response.headers[HttpHeaders.ETAG]).isNotBlank()
    }

    @Test
    fun `mobile app homepage requests get the short cache-control ttl`() {
        val response = endpointInvoker.invoke(
            path = "/api/etag/layout/home",
            headers = httpHeadersOf(AppHeaders.APP_OS to AppHeaders.APP_OS_IOS),
        )

        assertThat(response.code).isEqualTo(200)
        assertThat(response.headers[HttpHeaders.CACHE_CONTROL]).isEqualTo("max-age=10")
    }

    @Test
    fun `non-mobile homepage requests use the default ttl`() {
        val response = endpointInvoker.invoke(path = "/api/etag/layout/home")

        assertThat(response.code).isEqualTo(200)
        assertThat(response.headers[HttpHeaders.CACHE_CONTROL]).isEqualTo("max-age=300")
    }

    @Test
    fun `no annotation means no etag headers`() {
        val response = endpointInvoker.invoke(path = "/api/etag/uncached")
        assertThat(response.headers.names()).doesNotContain(HttpHeaders.ETAG, HttpHeaders.CACHE_CONTROL)
    }

    @Test
    fun `errors are not cached`() {
        val response = endpointInvoker.invoke(path = "/api/etag/error")
        assertThat(response.code).isEqualTo(404)
        assertThat(response.headers.names()).doesNotContain(HttpHeaders.ETAG, HttpHeaders.CACHE_CONTROL)
    }

    @Test
    fun `does not cache responses for logged-out sessions`() {
        sessionDataProvider.set(anonymousUser)

        val response = endpointInvoker.invoke(path = "/api/etag/home")

        assertThat(response.code).isEqualTo(200)
        assertThat(response.headers.names()).doesNotContain(HttpHeaders.ETAG, HttpHeaders.CACHE_CONTROL, HttpHeaders.AGE)
    }

    @Test
    fun `does not cache mobile homepage requests for logged-out sessions`() {
        sessionDataProvider.set(anonymousUser)

        val response = endpointInvoker.invoke(
            path = "/api/etag/layout/home",
            headers = httpHeadersOf(AppHeaders.APP_OS to AppHeaders.APP_OS_IOS),
        )

        assertThat(response.code).isEqualTo(200)
        assertThat(response.headers.names()).doesNotContain(HttpHeaders.ETAG, HttpHeaders.CACHE_CONTROL, HttpHeaders.AGE)
    }

    @Test
    fun `kill switch disables etag headers even on annotated endpoint`() {
        settingsMutator.writeSingleValue(DISABLE_ETAG_CACHE_CONTROL_INTERCEPTOR, true)

        val response = endpointInvoker.invoke(path = "/api/etag/home")

        assertThat(response.code).isEqualTo(200)
        assertThat(response.headers.names()).doesNotContain(HttpHeaders.ETAG, HttpHeaders.CACHE_CONTROL)
    }

    @Test
    fun `sets vary on accept`() {
        val response = endpointInvoker.invoke(path = "/api/etag/home")
        // Appended to any existing Vary (e.g. Accept-Encoding), which the server coalesces into one header.
        assertThat(response.headers[HttpHeaders.VARY]).contains(HttpHeaders.ACCEPT)
    }

    @Test
    fun `json and protobuf representations get distinct etags`() {
        val jsonEtag = endpointInvoker.invoke(
            path = "/api/etag/proto",
            headers = httpHeadersOf(HttpHeaders.ACCEPT to MediaTypes.APPLICATION_JSON),
        ).headers[HttpHeaders.ETAG]
        val protobufEtag = endpointInvoker.invoke(
            path = "/api/etag/proto",
            headers = httpHeadersOf(HttpHeaders.ACCEPT to MediaTypes.APPLICATION_PROTOBUF),
        ).headers[HttpHeaders.ETAG]

        assertThat(jsonEtag).isNotBlank()
        assertThat(protobufEtag).isNotBlank()
        assertThat(jsonEtag).isNotEqualTo(protobufEtag)
    }

    @Test
    fun `a json etag does not validate a protobuf request`() {
        val jsonEtag = endpointInvoker.invoke(
            path = "/api/etag/proto",
            headers = httpHeadersOf(HttpHeaders.ACCEPT to MediaTypes.APPLICATION_JSON),
        ).headers[HttpHeaders.ETAG]!!

        val response = endpointInvoker.invoke(
            path = "/api/etag/proto",
            headers = httpHeadersOf(
                HttpHeaders.ACCEPT to MediaTypes.APPLICATION_PROTOBUF,
                HttpHeaders.IF_NONE_MATCH to jsonEtag,
            ),
        )

        assertThat(response.code).isEqualTo(200)
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(
                object : Module by Modules.override(TestMiskCoreModule())
                    .with(
                        object : KAbstractModule() {
                            override fun configure() {
                                bind<SessionDataProvider>().to<GlobalTestSessionDataProvider>()
                                bind<TestSessionDataProvider>().to<GlobalTestSessionDataProvider>()
                            }
                        },
                    ) {},
            )
            install(ExceptionMapperModule.create<NotModifiedException, NotModifiedExceptionMapper>())
            multibind<ApplicationInterceptor.Factory>().to<EntityTagCacheControlInterceptor.Factory>()
            install(WebActionModule.create<EntityTagTestAction>())
            install(WebActionModule.create<UncachedTestAction>())
        }
    }

    @Singleton
    @TagProductArea(ProductArea.TEST)
    class EntityTagTestAction @Inject constructor() : WebAction {
        @Get("/api/etag/home")
        @EntityTagCacheControlHeader
        @Unauthenticated
        fun home(): String = "OK"

        // Path contains "layout/home" so it exercises the monolith-parity mobile short-TTL branch.
        @Get("/api/etag/layout/home")
        @EntityTagCacheControlHeader
        @Unauthenticated
        fun layoutHome(): String = "OK"

        @Get("/api/etag/error")
        @EntityTagCacheControlHeader
        @Unauthenticated
        fun error(): Response<String> = Response("Not Found", statusCode = 404)

        // Serves the same object as JSON or protobuf so the representation-specific ETag can be exercised.
        @Get("/api/etag/proto")
        @EntityTagCacheControlHeader
        @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
        @Unauthenticated
        fun proto(): BasicUser = BasicUser()
    }

    @Singleton
    @TagProductArea(ProductArea.TEST)
    class UncachedTestAction @Inject constructor() : WebAction {
        @Get("/api/etag/uncached")
        @Unauthenticated
        fun uncached(): String = "OK"
    }
}

private val retailerUser: BasicUser = BasicUser(roles = listOf(UserRole.RETAILER), retailerToken = "retailer")
private val anonymousUser: BasicUser = BasicUser()
