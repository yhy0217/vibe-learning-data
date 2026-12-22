package com.faire.misk.web

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.PathParamUrlDecoded
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.extractors.PathParamUrlDecodedFeatureBinding
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.FeatureBinding
import misk.web.Get
import misk.web.WebActionModule
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class PathParamUrlDecodedTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    fun `path parameters are URL decoded`() {
        val response = endpointInvoker.invoke(
            method = "GET",
            path = "/search/candy%20candle",
        )

        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo("candy candle")
    }

    @Test
    fun `path parameters without encoding work normally`() {
        val response = endpointInvoker.invoke(
            method = "GET",
            path = "/search/candle",
        )

        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo("candle")
    }

    @Test
    fun `path parameters with special characters are decoded`() {
        val response = endpointInvoker.invoke(
            method = "GET",
            path = "/search/caf%C3%A9", // café in UTF-8 encoding
        )

        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo("café")
    }

    @Test
    fun `path parameters with actual spaces get encoded and then decoded`() {
        // When a URL contains actual spaces, they should be automatically encoded by the HTTP client
        // and then decoded by our feature binding
        val response = endpointInvoker.invoke(
            method = "GET",
            path = "/search/candy candle", // This will be automatically encoded as candy%20candle
        )

        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo("candy candle")
    }

    @Test
    fun `multiple path parameters are all decoded correctly`() {
        val response = endpointInvoker.invoke(
            method = "GET",
            path = "/category/home%20%26%20garden/subcategory/outdoor%20furniture", // "home & garden" and "outdoor furniture"
        )

        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo("c1: home & garden, c2: outdoor furniture")
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(MiskCommonWireFilterModule())
            install(TestMiskCoreModule())

            // Register our custom feature binding
            multibind<FeatureBinding.Factory>().to<PathParamUrlDecodedFeatureBinding.Factory>()

            install(WebActionModule.create<TestAction>())
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            @Get("/search/{searchTerm}")
            @Unauthenticated
            fun search(@PathParamUrlDecoded("searchTerm") searchTerm: String): String {
                return searchTerm
            }

            @Get("/category/{c1}/subcategory/{c2}")
            @Unauthenticated
            fun categorySearch(
                @PathParamUrlDecoded("c1") c1: String,
                @PathParamUrlDecoded("c2") c2: String,
            ): String {
                return "c1: $c1, c2: $c2"
            }
        }
    }
}
