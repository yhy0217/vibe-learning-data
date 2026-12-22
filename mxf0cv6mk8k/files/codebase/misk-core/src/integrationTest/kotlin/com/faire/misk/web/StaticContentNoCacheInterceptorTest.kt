package com.faire.misk.web

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.GlobalTestSessionDataProvider
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.UserSession
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.proto.data.BasicUser
import com.faire.proto.data.UserRole
import com.faire.webserver.CacheControlHeader
import com.faire.webserver.ExtraMediaTypes
import com.google.inject.Module
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.ApplicationInterceptor
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.PathParam
import misk.web.ResponseBody
import misk.web.ResponseContentType
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.toResponseBody
import okhttp3.Headers.Companion.headersOf
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import misk.web.Response as MiskResponse

private const val CSV_BODY = "a,b"
private const val EXPLICIT_CACHE_CONTROL = "private, max-age=60"

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class StaticContentNoCacheInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @BeforeEach
    fun setup() {
        sessionDataProvider.set(retailerUser)
    }

    @Test
    fun `adds no-cache to static content of logged-in endpoints`() {
        val response = endpointInvoker.invoke(path = "/api/static-content/logged-in.csv")
        assertThat(response.headers["Cache-Control"]).isEqualTo("no-cache")
    }

    @Test
    fun `does not add no-cache to public endpoints`() {
        val response = endpointInvoker.invoke(path = "/api/static-content/public.csv")
        assertThat(response.headers.names()).doesNotContain("Cache-Control")
    }

    @Test
    fun `adds no-cache based on the requested path for templated paths`() {
        val pdfResponse = endpointInvoker.invoke(path = "/api/static-content/files/report.pdf")
        assertThat(pdfResponse.headers["Cache-Control"]).isEqualTo("no-cache")

        val extensionlessResponse = endpointInvoker.invoke(path = "/api/static-content/files/report")
        assertThat(extensionlessResponse.headers.names()).doesNotContain("Cache-Control")
    }

    @Test
    fun `adds no-cache when the extension dot is percent-encoded`() {
        val upperCaseResponse = endpointInvoker.invoke(path = "/api/static-content/files/report%2Ecsv")
        assertThat(upperCaseResponse.headers["Cache-Control"]).isEqualTo("no-cache")

        val lowerCaseResponse = endpointInvoker.invoke(path = "/api/static-content/files/report%2ecsv")
        assertThat(lowerCaseResponse.headers["Cache-Control"]).isEqualTo("no-cache")
    }

    @Test
    fun `does not add no-cache to paths without a cached extension`() {
        val response = endpointInvoker.invoke(path = "/api/static-content/export")
        assertThat(response.headers.names()).doesNotContain("Cache-Control")
    }

    @Test
    fun `does not add no-cache to endpoints with a cache control annotation`() {
        val response = endpointInvoker.invoke(path = "/api/static-content/annotated.csv")
        assertThat(response.headers.names()).doesNotContain("Cache-Control")
    }

    @Test
    fun `keeps explicit cache control headers`() {
        val response = endpointInvoker.invoke(path = "/api/static-content/explicit.csv")
        assertThat(response.headers.values("Cache-Control")).containsExactly(EXPLICIT_CACHE_CONTROL)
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
            multibind<ApplicationInterceptor.Factory>().to<StaticContentNoCacheInterceptor.Factory>()
            install(WebActionModule.create<StaticContentTestAction>())
        }
    }

    @Singleton
    @TagProductArea(ProductArea.TEST)
    class StaticContentTestAction @Inject constructor() : WebAction {
        @Get("/api/static-content/logged-in.csv")
        @ResponseContentType(ExtraMediaTypes.TEXT_CSV)
        @UserSession(allowedRoles = [UserRole.RETAILER])
        fun loggedInCsv(): ResponseBody = CSV_BODY.toResponseBody()

        @Get("/api/static-content/public.csv")
        @ResponseContentType(ExtraMediaTypes.TEXT_CSV)
        @UserSession(allowPublic = true)
        fun publicCsv(): ResponseBody = CSV_BODY.toResponseBody()

        @Get("/api/static-content/files/{name}")
        @ResponseContentType(ExtraMediaTypes.APPLICATION_PDF)
        @UserSession(allowedRoles = [UserRole.RETAILER])
        fun file(@PathParam name: String): ResponseBody = name.toResponseBody()

        @Get("/api/static-content/export")
        @ResponseContentType(ExtraMediaTypes.TEXT_CSV)
        @UserSession(allowedRoles = [UserRole.RETAILER])
        fun export(): ResponseBody = CSV_BODY.toResponseBody()

        @Get("/api/static-content/annotated.csv")
        @ResponseContentType(ExtraMediaTypes.TEXT_CSV)
        @UserSession(allowedRoles = [UserRole.RETAILER])
        @CacheControlHeader(maxAgeSeconds = 10)
        fun annotatedCsv(): ResponseBody = CSV_BODY.toResponseBody()

        @Get("/api/static-content/explicit.csv")
        @ResponseContentType(ExtraMediaTypes.TEXT_CSV)
        @UserSession(allowedRoles = [UserRole.RETAILER])
        fun explicitCsv(): MiskResponse<ResponseBody> = MiskResponse(
            body = CSV_BODY.toResponseBody(),
            headers = headersOf("Cache-Control", EXPLICIT_CACHE_CONTROL),
        )
    }
}

private val retailerUser: BasicUser = BasicUser(roles = listOf(UserRole.RETAILER), retailerToken = "retailer")
