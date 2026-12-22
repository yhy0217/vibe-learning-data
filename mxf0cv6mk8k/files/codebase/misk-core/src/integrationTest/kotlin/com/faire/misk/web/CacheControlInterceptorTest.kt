package com.faire.misk.web

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.GlobalTestSessionDataProvider
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.proto.data.BasicUser
import com.faire.proto.data.UserRole
import com.faire.settings.SettingOverrideEdgeCachePolicy
import com.faire.webserver.CacheControlHeader
import com.faire.webserver.FakeCacheControlGate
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
import misk.web.WebActionModule
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class CacheControlInterceptorTest {
    private var settingOverrideBypassesEdgeCache = false

    @MiskTestModule
    private val module = TestModule(
        SettingOverrideEdgeCachePolicy { settingOverrideBypassesEdgeCache },
    )

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var cacheControlGate: FakeCacheControlGate

    @BeforeEach
    fun setup() {
        settingOverrideBypassesEdgeCache = false
        cacheControlGate.reset()
        sessionDataProvider.set(retailerUser)
    }

    @Test
    fun `sets class-specific cache control header correctly`() {
        val response = endpointInvoker.invoke(path = "/api/cached/inherited")
        assertThat(response.headers.names()).doesNotContain("Cache-Control")
        assertThat(response.headers["Cloudflare-CDN-Cache-Control"]).isEqualTo("max-age=10")
    }

    @Test
    fun `does not set edge cache headers for admin users`() {
        sessionDataProvider.set(adminUser)
        val response = endpointInvoker.invoke(path = "/api/cached/inherited")
        assertThat(response.headers["Cache-Control"]).isEqualTo("max-age=10")
        assertThat(response.headers.names()).doesNotContain("Cloudflare-CDN-Cache-Control")
    }

    @Test
    fun `does not set edge cache headers when impersonating users`() {
        sessionDataProvider.set(retailerUser, isEmployeeImpersonating = true)
        val response = endpointInvoker.invoke(path = "/api/cached/inherited")
        assertThat(response.headers["Cache-Control"]).isEqualTo("max-age=10")
        assertThat(response.headers.names()).doesNotContain("Cloudflare-CDN-Cache-Control")
    }

    @Test
    fun `does not set edge cache headers when setting override bypasses edge cache`() {
        sessionDataProvider.setLoggedOutUser()
        settingOverrideBypassesEdgeCache = true
        val response = endpointInvoker.invoke(path = "/api/cached/inherited")
        assertThat(response.headers["Cache-Control"]).isEqualTo("no-store")
        assertThat(response.headers["Cloudflare-CDN-Cache-Control"]).isEqualTo("no-store")

        val errorResponse = endpointInvoker.invoke(path = "/api/cached/404")
        assertThat(errorResponse.headers["Cache-Control"]).isEqualTo("no-store")
        assertThat(errorResponse.headers["Cloudflare-CDN-Cache-Control"]).isEqualTo("no-store")
    }

    @Test
    fun `sets method-specific header correctly`() {
        val response = endpointInvoker.invoke(path = "/api/cached/overridden")
        assertThat(response.headers.names()).doesNotContain("Cache-Control")
        assertThat(response.headers["Cloudflare-CDN-Cache-Control"]).isEqualTo("max-age=20")
    }

    @Test
    fun `sets non-edge cache header correctly`() {
        val response = endpointInvoker.invoke(path = "/api/cached/not-edge-cached")
        assertThat(response.headers.names()).doesNotContain("Cloudflare-CDN-Cache-Control")
        assertThat(response.headers["Cache-Control"]).isEqualTo("max-age=10")
    }

    @Test
    fun `sets private cache header when the gate is enabled`() {
        val response = endpointInvoker.invoke(path = "/api/cached/gated")
        assertThat(response.headers["Cache-Control"]).isEqualTo("private, max-age=10")
        assertThat(response.headers.names()).doesNotContain("Cloudflare-CDN-Cache-Control")
    }

    @Test
    fun `leaves the response untouched when the gate is disabled`() {
        cacheControlGate.enabled = false
        settingOverrideBypassesEdgeCache = true
        val response = endpointInvoker.invoke(path = "/api/cached/gated")
        assertThat(response.headers.names()).doesNotContain("Cache-Control")
        assertThat(response.headers.names()).doesNotContain("Cloudflare-CDN-Cache-Control")
    }

    @Test
    fun `does not consult the gate for errors`() {
        val response = endpointInvoker.invoke(path = "/api/cached/gated-404")
        assertThat(response.headers.names()).doesNotContain("Cache-Control")
        assertThat(cacheControlGate.isEnabledCallCount).isEqualTo(0)
    }

    @Test
    fun `errors are not cached`() {
        val response = endpointInvoker.invoke(path = "/api/cached/404")
        assertThat(response.headers.names()).doesNotContain("Cache-Control")
        assertThat(response.headers.names()).doesNotContain("Cloudflare-CDN-Cache-Control")
    }

    @Test
    fun `no annotation means no cache control headers`() {
        val response = endpointInvoker.invoke(path = "/api/uncached")
        assertThat(response.headers.names()).doesNotContain("Cache-Control")
        assertThat(response.headers.names()).doesNotContain("Cloudflare-CDN-Cache-Control")
    }

    private class TestModule(
        private val settingOverrideEdgeCachePolicy: SettingOverrideEdgeCachePolicy,
    ) : KAbstractModule() {
        override fun configure() {
            install(
                object : Module by Modules.override(TestMiskCoreModule())
                    .with(
                        object : KAbstractModule() {
                            override fun configure() {
                                bind<SessionDataProvider>().to<GlobalTestSessionDataProvider>()
                                bind<TestSessionDataProvider>().to<GlobalTestSessionDataProvider>()
                                bind<SettingOverrideEdgeCachePolicy>().toInstance(settingOverrideEdgeCachePolicy)
                            }
                        },
                    ) {},
            )
            multibind<ApplicationInterceptor.Factory>().to<CacheControlInterceptor.Factory>()
            install(WebActionModule.create<CachedTestAction>())
            install(WebActionModule.create<UncachedTestAction>())
        }
    }

    @Singleton
    @TagProductArea(ProductArea.TEST)
    @CacheControlHeader(maxAgeSeconds = 10)
    class CachedTestAction @Inject constructor() : WebAction {
        @Get("/api/cached/inherited")
        @Unauthenticated
        fun inherited(): String = "OK"

        @Get("/api/cached/overridden")
        @CacheControlHeader(maxAgeSeconds = 20)
        @Unauthenticated
        fun overridden(): String = "OK"

        @Get("/api/cached/not-edge-cached")
        @CacheControlHeader(maxAgeSeconds = 10, edgeCacheOnly = false)
        @Unauthenticated
        fun notEdgeCached(): String = "OK"

        @Get("/api/cached/gated")
        @CacheControlHeader(
            maxAgeSeconds = 10,
            edgeCacheOnly = false,
            privateCache = true,
            gate = FakeCacheControlGate::class,
        )
        @Unauthenticated
        fun gated(): String = "OK"

        @Get("/api/cached/gated-404")
        @CacheControlHeader(
            maxAgeSeconds = 10,
            edgeCacheOnly = false,
            privateCache = true,
            gate = FakeCacheControlGate::class,
        )
        @Unauthenticated
        fun gatedError(): Response<String> = Response("Not Found", statusCode = 404)

        @Get("/api/cached/404")
        @Unauthenticated
        fun error(): Response<String> = Response("Not Found", statusCode = 404)
    }

    @Singleton
    @TagProductArea(ProductArea.TEST)
    class UncachedTestAction @Inject constructor() : WebAction {
        @Get("/api/uncached")
        @Unauthenticated
        fun uncached(): String = "OK"
    }
}

private val retailerUser: BasicUser = BasicUser(roles = listOf(UserRole.RETAILER), retailerToken = "retailer")
private val adminUser: BasicUser = BasicUser(roles = listOf(UserRole.ADMIN))
